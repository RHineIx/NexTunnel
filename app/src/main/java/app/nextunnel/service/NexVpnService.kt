package app.nextunnel.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import app.nextunnel.MainActivity
import app.nextunnel.R
import app.nextunnel.data.ConfigStore
import app.nextunnel.data.SecureTime
import app.nextunnel.data.Settings
import app.nextunnel.engine.EngineManager
import app.nextunnel.engine.TunnelState

class NexVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null
    @Volatile private var userStopped = false
    @Volatile private var reconnecting = false
    @Volatile private var monitorGeneration = 0
    // Survives across monitor generations: each reconnect spawns a fresh
    // monitor, so a local counter would reset to 0 every cycle and the
    // 5-attempt cap would never trigger (endless VPN icon flapping if the
    // engine keeps crashing seconds after each restart).
    @Volatile private var reconnectAttempts = 0
    @Volatile private var activeExpiresAt = 0L
    // Startup generation: bumped on every start request and every stop,
    // so a startTunnel thread that was overtaken by Disconnect/revoke
    // (or a newer start) aborts instead of resurrecting an unmonitored
    // tunnel the user explicitly stopped.
    @Volatile private var startGeneration = 0
    @Volatile private var activeStartGen = 0
    private val startLock = Any()

    // Expiry uses the rollback-guarded clock (see SecureTime): turning
    // the device clock back cannot extend an expired config.
    private fun isExpired(expiresAt: Long): Boolean =
        SecureTime.isExpired(this, expiresAt)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                userStopped = true
                stopTunnel()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                // App, boot receiver and tile can all request start. Reserve the
                // connecting state before the worker runs to reject duplicate starts.
                // Blocked counts too: the kill switch is holding the TUN,
                // and a fresh start over it would replace the interface
                // (and leak the old fd) instead of unblocking cleanly.
                if (TunnelState.connected.value || TunnelState.connecting.value ||
                    TunnelState.blocked.value || reconnecting
                ) {
                    return START_STICKY
                }
                TunnelState.connecting.value = true
                userStopped = false
                // Foreground-service contract: must call startForeground
                // promptly after startForegroundService, before any
                // early-exit path in the worker can stopSelf.
                runCatching { startForegroundNotification("Connecting…") }
                reconnectAttempts = 0 // fresh user-initiated connect
                val gen = ++startGeneration
                // Engine startup waits for the SOCKS port: keep it off
                // the main thread or the UI freezes (ANR).
                Thread {
                    try {
                        startTunnel(gen)
                    } catch (e: Exception) {
                        // Same rule as a false return: if the TUN is
                        // already up and the kill switch is on, hold it
                        // blocked instead of tearing down into a leak.
                        enterBlockedOrStop("VPN startup failed: ${e.message}")
                    }
                }.apply { isDaemon = true; start() }
            }
        }
        return START_STICKY
    }

    /**
     * True when this startup was overtaken (stop/revoke/newer start):
     * cleans up what it started and the caller must return at once.
     * If a newer start is already in flight it owns the engines (its
     * startEngine stopAll()s ours), so only our own TUN fd is closed.
     */
    private fun abortIfStale(gen: Int, pfd: ParcelFileDescriptor? = null): Boolean {
        if (gen == startGeneration && !userStopped) return false
        val newerStartOwnsEngines: Boolean
        synchronized(startLock) {
            newerStartOwnsEngines = activeStartGen != 0 && activeStartGen != gen
            if (activeStartGen == gen) {
                activeStartGen = 0
                TunnelState.connecting.value = false
            }
            if (pfd != null && tunInterface === pfd) tunInterface = null
        }
        if (pfd != null) runCatching { pfd.close() }
        if (!newerStartOwnsEngines) EngineManager.stopAll()
        TunnelState.log("WARN", "Startup aborted (stopped during connect)")
        return true
    }

    private fun startTunnel(gen: Int = startGeneration) {
        synchronized(startLock) {
            if (gen != startGeneration) return
            activeStartGen = gen
        }
        TunnelState.logsEnabled = Settings.getBool(this, "logsEnabled", false)
        val configs = ConfigStore.load(this)
        val selectedId = Settings.getLong(this, "selectedId", configs.firstOrNull()?.id ?: 0L)
        val config = configs.firstOrNull { it.id == selectedId }
        if (config == null) {
            TunnelState.log("ERROR", "No config selected")
            TunnelState.connecting.value = false
            stopSelf()
            return
        }
        if (isExpired(config.expiresAt)) {
            TunnelState.log("ERROR", "Config expired: ${config.name}")
            TunnelState.connecting.value = false
            stopSelf()
            return
        }
        activeExpiresAt = config.expiresAt
        val socksPort = Settings.getInt(this, "localPort", 10808)
        val dns1 = Settings.getString(this, "dns1", "1.1.1.1")
        val dns2 = Settings.getString(this, "dns2", "9.9.9.9")

        TunnelState.connecting.value = true
        TunnelState.activeName.value = config.name
        if (abortIfStale(gen)) return
        startForegroundNotification(config.name)

        // 1) TUN first: from this moment traffic enters the tunnel
        // interface and blackholes until the engines are up, so the
        // connect window cannot leak onto the direct connection
        // (kill switch covers startup, not only mid-session drops).
        val builder = Builder()
            .setSession("NexTunnel · ${config.name}")
            .setMtu(1500)
            .addAddress("172.19.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .setBlocking(false)
        // DNS servers for the TUN (plain IPs only; DoH URLs go to Xray DNS).
        listOf(dns1, dns2).filter { ip -> ip.split(".").let { it.size == 4 && it.all { o -> o.toIntOrNull() in 0..255 } } }
            .ifEmpty { listOf("1.1.1.1") }
            .forEach { runCatching { builder.addDnsServer(it) } }
        // Per-app proxy, two modes: only selected apps enter the tunnel,
        // or selected apps are excluded and everything else enters.
        val perApp = Settings.getBool(this, "perApp", false)
        val perAppExclude = Settings.getString(this, "perAppMode", "only") == "exclude"
        val selectedApps = Settings.getStringSet(this, "perAppPackages")
        if (perApp && !perAppExclude) {
            var added = 0
            selectedApps.forEach { pkg ->
                if (pkg != packageName) runCatching { builder.addAllowedApplication(pkg); added++ }
            }
            if (added == 0) {
                TunnelState.log("ERROR", "Per-app proxy on but no valid apps selected")
                EngineManager.stopAll()
                TunnelState.connecting.value = false
                stopSelf()
                return
            }
            TunnelState.log("INFO", "Per-app proxy: $added app(s) routed through tunnel")
        } else if (perApp && perAppExclude) {
            var excluded = 0
            selectedApps.forEach { pkg ->
                if (pkg != packageName) runCatching { builder.addDisallowedApplication(pkg); excluded++ }
            }
            runCatching { builder.addDisallowedApplication(packageName) }
            TunnelState.log("INFO", "Per-app proxy: $excluded app(s) excluded from tunnel")
        } else {
            // Our own uid (incl. engine child processes) must bypass the VPN,
            // otherwise the engine's outbound socket loops into the TUN.
            runCatching { builder.addDisallowedApplication(packageName) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        val pfd = builder.establish()
        if (pfd == null) {
            TunnelState.log("ERROR", "VPN establish failed (permission?)")
            EngineManager.stopAll()
            TunnelState.connecting.value = false
            stopSelf()
            return
        }
        tunInterface = pfd
        if (abortIfStale(gen, pfd)) return
        // 2) Core engine with local SOCKS inbound (our uid bypasses
        // the TUN, so its outbound socket cannot loop).
        if (!EngineManager.startEngine(this, config, socksPort, dns1, dns2)) {
            enterBlockedOrStop("Engine failed to start")
            return
        }
        if (abortIfStale(gen, pfd)) return
        if (!EngineManager.startTun2Socks(this, pfd, socksPort)) {
            enterBlockedOrStop("tun2socks failed to start")
            return
        }
        if (abortIfStale(gen, pfd)) return
        synchronized(startLock) { if (activeStartGen == gen) activeStartGen = 0 }
        TunnelState.connected.value = true
        TunnelState.connecting.value = false
        TunnelState.blocked.value = false
        TunnelState.log("INFO", "Connected · ${config.name} via ${config.coreLabel}")
        if (Settings.getBool(this, "checkUdp", true)) {
            Thread {
                val ok = EngineManager.checkUdp(socksPort)
                TunnelState.log(if (ok) "INFO" else "WARN",
                    if (ok) "UDP check passed (DNS over tunnel)" else "UDP check failed — UDP may not work on this server")
            }.apply { isDaemon = true; start() }
        }
        startReconnectMonitor()
    }

    /**
     * Watchdog: if the core engine OR tun2socks dies while connected and
     * the user did not stop, auto-reconnect (when enabled) or disconnect
     * cleanly — never sit "connected" with traffic blackholing.
     */
    private fun startReconnectMonitor() {
        val generation = ++monitorGeneration
        Thread {
            val stableSince = System.currentTimeMillis()
            var lastProbeAt = stableSince
            var probeFailures = 0
            while (!userStopped && generation == monitorGeneration) {
                Thread.sleep(3000)
                if (userStopped || generation != monitorGeneration) break
                // Enforce expiry during the session, not only at start:
                // a session begun before expiry must not run forever.
                if (isExpired(activeExpiresAt)) {
                    // Expiry must not leak either: with the kill
                    // switch on, hold the TUN blocked until the user
                    // disconnects manually.
                    if (Settings.getBool(this, "killSwitch", false) && tunInterface != null) {
                        TunnelState.log("ERROR", "Config expired — kill switch blocking traffic")
                        EngineManager.stopAll()
                        TunnelState.connected.value = false
                        TunnelState.connecting.value = false
                        TunnelState.blocked.value = true
                        startForegroundNotification("Config expired", blocked = true)
                    } else {
                        TunnelState.log("ERROR", "Config expired during session — disconnecting")
                        userStopped = true
                        stopTunnel()
                        stopSelf()
                    }
                    break
                }
                if (reconnecting) continue
                if (EngineManager.isEngineAlive() && EngineManager.isTunAlive()) {
                    // Process liveness is not path health: probe the
                    // upstream through the SOCKS inbound every ~25s.
                    // 3 consecutive failures = dead path (carrier drop,
                    // server gone) and fall through to the same
                    // kill-switch / auto-reconnect handling as a
                    // process death below.
                    val nowMs = System.currentTimeMillis()
                    if (TunnelState.connected.value && nowMs - lastProbeAt >= 25_000) {
                        lastProbeAt = nowMs
                        val socksPort = Settings.getInt(this, "localPort", 10808)
                        if (EngineManager.probeUpstream(socksPort)) {
                            if (probeFailures > 0) {
                                TunnelState.log("INFO", "Upstream probe recovered")
                            }
                            probeFailures = 0
                        } else {
                            probeFailures++
                            TunnelState.log("WARN", "Upstream probe failed ($probeFailures/3)")
                        }
                        if (userStopped || generation != monitorGeneration) break
                    }
                    if (probeFailures < 3) {
                        // A full minute of stability earns a fresh retry budget.
                        if (System.currentTimeMillis() - stableSince >= 60_000 &&
                            probeFailures == 0
                        ) {
                            reconnectAttempts = 0
                        }
                        continue
                    }
                    TunnelState.log("ERROR", "Upstream unreachable — restarting tunnel")
                }
                // A tunnel process died mid-session, or the upstream
                // path is dead while the processes live.
                if (Settings.getBool(this, "killSwitch", false) && tunInterface != null) {
                    // Kill switch: keep the TUN up so traffic is blocked
                    // (blackholed) instead of leaking onto the direct
                    // connection, and keep retrying the engines on the
                    // same TUN until the user disconnects manually.
                    reconnecting = true
                    TunnelState.connected.value = false
                    TunnelState.connecting.value = true
                    TunnelState.blocked.value = true
                    TunnelState.log("ERROR", "Tunnel dropped — kill switch blocking traffic, reconnecting…")
                    startForegroundNotification("Reconnecting…", blocked = true)
                    EngineManager.stopAll()
                    var attempt = 0
                    while (!userStopped && generation == monitorGeneration) {
                        attempt++
                        sleepInterruptible(minOf(2000L * attempt, 30_000L), generation)
                        if (userStopped || generation != monitorGeneration) break
                        if (restartEnginesOnTun()) {
                            TunnelState.log("INFO", "Kill switch: tunnel restored (attempt $attempt)")
                            break
                        }
                        TunnelState.log("WARN", "Kill switch: reconnect attempt $attempt failed, traffic still blocked")
                        EngineManager.stopAll()
                    }
                    reconnecting = false
                    break // restartEnginesOnTun spawns a fresh monitor
                }
                if (!Settings.getBool(this, "autoReconnect", true)) {
                    TunnelState.log("ERROR", "Tunnel down — disconnecting (auto-reconnect is off)")
                    stopTunnel()
                    stopSelf()
                    break
                }
                if (reconnectAttempts >= 5) {
                    TunnelState.log("ERROR", "Auto-reconnect gave up after 5 attempts")
                    stopTunnel()
                    stopSelf()
                    break
                }
                val attempt = ++reconnectAttempts
                reconnecting = true
                TunnelState.log("WARN", "Tunnel down — auto-reconnect attempt $attempt/5")
                TunnelState.connected.value = false
                stopTunnel()
                val gen = startGeneration
                sleepInterruptible(2000L * attempt, monitorGeneration)
                if (!userStopped) startTunnel(gen)
                reconnecting = false
                break // startTunnel spawns a fresh monitor
            }
        }.apply { isDaemon = true; start() }
    }

    /**
     * Restart core engine + hev on the existing TUN interface (kill
     * switch path): the TUN never closes, so no traffic can leak while
     * the engines come back.
     */
    private fun restartEnginesOnTun(): Boolean {
        val pfd = tunInterface ?: return false
        val configs = ConfigStore.load(this)
        val selectedId = Settings.getLong(this, "selectedId", configs.firstOrNull()?.id ?: 0L)
        val config = configs.firstOrNull { it.id == selectedId }
            ?: return false
        if (isExpired(config.expiresAt)) return false
        activeExpiresAt = config.expiresAt
        val socksPort = Settings.getInt(this, "localPort", 10808)
        if (!EngineManager.startEngine(
                this, config, socksPort,
                Settings.getString(this, "dns1", "1.1.1.1"),
                Settings.getString(this, "dns2", "9.9.9.9"),
            )
        ) return false
        if (userStopped) { EngineManager.stopAll(); return false }
        if (!EngineManager.startTun2Socks(this, pfd, socksPort)) return false
        if (userStopped) { EngineManager.stopAll(); return false }
        TunnelState.connected.value = true
        TunnelState.connecting.value = false
        TunnelState.blocked.value = false
        TunnelState.log("INFO", "Connected · ${config.name} via ${config.coreLabel}")
        startForegroundNotification(config.name)
        startReconnectMonitor()
        return true
    }

    /** Backoff sleep in 250ms slices so a manual stop interrupts it. */
    private fun sleepInterruptible(ms: Long, generation: Int) {
        var remaining = ms
        while (remaining > 0 && !userStopped && generation == monitorGeneration) {
            val slice = minOf(250L, remaining)
            Thread.sleep(slice)
            remaining -= slice
        }
    }

    /**
     * Startup failed with the TUN already up: with the kill switch
     * on, hold it blocked (no leak) until manual disconnect;
     * otherwise tear down cleanly.
     */
    private fun enterBlockedOrStop(reason: String) {
        EngineManager.stopAll()
        TunnelState.connecting.value = false
        if (Settings.getBool(this, "killSwitch", false) && tunInterface != null && !userStopped) {
            TunnelState.blocked.value = true
            TunnelState.log("ERROR", "$reason — kill switch blocking traffic")
            startForegroundNotification(reason, blocked = true)
        } else {
            TunnelState.log("ERROR", reason)
            stopTunnel()
            stopSelf()
        }
    }

    private fun stopTunnel() {
        // Invalidate any in-flight reconnect loop: without this a manual
        // stop during backoff left `reconnecting` true and onStartCommand
        // silently rejected new starts (dead Connect/QS tile) for up to
        // the remaining backoff (30s kill switch / 10s auto-reconnect).
        reconnecting = false
        monitorGeneration++
        // Invalidate any in-flight startup thread (see abortIfStale).
        startGeneration++
        synchronized(startLock) { activeStartGen = 0 }
        SecureTime.persist(this)
        val wasActive = tunInterface != null ||
            TunnelState.connected.value || TunnelState.connecting.value ||
            TunnelState.blocked.value
        EngineManager.stopAll()
        runCatching { tunInterface?.close() }
        tunInterface = null
        TunnelState.connected.value = false
        TunnelState.connecting.value = false
        TunnelState.blocked.value = false
        // stopTunnel runs again from onDestroy after a normal stop;
        // only log the disconnect once.
        if (wasActive) TunnelState.log("WARN", "Disconnected")
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() {
        userStopped = true
        stopTunnel()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

    private fun startForegroundNotification(name: String, blocked: Boolean = false) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "NexTunnel", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, NexVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        @Suppress("DEPRECATION")
        val builder = if (android.os.Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        val notification: Notification = builder
            .setContentTitle(if (blocked) "NexTunnel blocked — kill switch" else "NexTunnel connected")
            .setContentText(name)
            .setSmallIcon(R.drawable.ic_tabler_shield_lock)
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, "Disconnect", stopIntent).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    companion object {
        const val ACTION_START = "app.nextunnel.START"
        const val ACTION_STOP = "app.nextunnel.STOP"
        private const val CHANNEL_ID = "nextunnel"
        private const val NOTIF_ID = 1001

        fun start(ctx: Context) {
            val intent = Intent(ctx, NexVpnService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(intent)
            else ctx.startService(intent)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, NexVpnService::class.java).setAction(ACTION_STOP))
        }
    }
}
