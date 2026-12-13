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
                if (TunnelState.connected.value || TunnelState.connecting.value || reconnecting) {
                    return START_STICKY
                }
                TunnelState.connecting.value = true
                userStopped = false
                reconnectAttempts = 0 // fresh user-initiated connect
                // Engine startup waits for the SOCKS port: keep it off
                // the main thread or the UI freezes (ANR).
                Thread {
                    try {
                        startTunnel()
                    } catch (e: Exception) {
                        TunnelState.log("ERROR", "VPN startup failed: ${e.message}")
                        stopTunnel()
                        stopSelf()
                    }
                }.apply { isDaemon = true; start() }
            }
        }
        return START_STICKY
    }

    private fun startTunnel() {
        val configs = ConfigStore.load(this)
        val selectedId = Settings.getLong(this, "selectedId", configs.firstOrNull()?.id ?: 0L)
        val config = configs.firstOrNull { it.id == selectedId } ?: configs.firstOrNull()
        if (config == null) {
            TunnelState.log("ERROR", "No config selected")
            TunnelState.connecting.value = false
            stopSelf()
            return
        }
        val socksPort = Settings.getInt(this, "localPort", 10808)
        val lanSharing = Settings.getBool(this, "lanSharing", false)
        val dns1 = Settings.getString(this, "dns1", "1.1.1.1")
        val dns2 = Settings.getString(this, "dns2", "9.9.9.9")

        TunnelState.connecting.value = true
        TunnelState.activeName.value = config.name
        startForegroundNotification(config.name)

        // 1) Core engine with local SOCKS inbound.
        if (!EngineManager.startEngine(this, config, socksPort, lanSharing, dns1, dns2)) {
            TunnelState.connecting.value = false
            stopSelf()
            return
        }

        // 2) TUN interface routing all traffic into tun2socks.
        val builder = Builder()
            .setSession("NexTunnel · ${config.name}")
            .setMtu(1500)
            .addAddress("172.19.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .setBlocking(false)
        // DNS servers for the TUN (plain IPs only; DoH URLs go to Xray DNS).
        listOf(dns1, dns2).filter { it.matches(Regex("[0-9.]+")) }
            .ifEmpty { listOf("1.1.1.1") }
            .forEach { runCatching { builder.addDnsServer(it) } }
        // Per-app proxy: only selected apps enter the tunnel.
        val perApp = Settings.getBool(this, "perApp", false)
        val allowedApps = Settings.getStringSet(this, "perAppPackages")
        if (perApp && allowedApps.isNotEmpty()) {
            var added = 0
            allowedApps.forEach { pkg ->
                if (pkg != packageName) runCatching { builder.addAllowedApplication(pkg); added++ }
            }
            TunnelState.log("INFO", "Per-app proxy: $added app(s) routed through tunnel")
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
        if (!EngineManager.startTun2Socks(this, pfd, socksPort)) {
            stopTunnel()
            stopSelf()
            return
        }
        TunnelState.connected.value = true
        TunnelState.connecting.value = false
        TunnelState.log("INFO", "Connected · ${config.name} via ${config.coreLabel}")
        if (Settings.getBool(this, "checkUdp", true)) {
            Thread {
                val ok = EngineManager.checkUdp(socksPort)
                TunnelState.log(if (ok) "INFO" else "WARN",
                    if (ok) "UDP check passed (DNS over tunnel)" else "UDP check failed — UDP may not work on this server")
            }.apply { isDaemon = true; start() }
        }
        startReconnectMonitor()
        startDiagnostics()
    }

    /**
     * Samples this uid's TrafficStats (engine children share the uid, so
     * this is tunnel traffic) every 2s: live speed + totals for the
     * Diagnostics card on the Logs screen.
     */
    private fun startDiagnostics() {
        val generation = monitorGeneration
        TunnelState.sessionStartMs.value = System.currentTimeMillis()
        Thread {
            val uid = android.os.Process.myUid()
            var lastRx = android.net.TrafficStats.getUidRxBytes(uid)
            var lastTx = android.net.TrafficStats.getUidTxBytes(uid)
            val baseRx = lastRx
            val baseTx = lastTx
            while (!userStopped && generation == monitorGeneration &&
                TunnelState.connected.value
            ) {
                Thread.sleep(2000)
                val rx = android.net.TrafficStats.getUidRxBytes(uid)
                val tx = android.net.TrafficStats.getUidTxBytes(uid)
                if (rx < 0 || tx < 0) continue
                TunnelState.downBps.value = ((rx - lastRx) / 2).coerceAtLeast(0)
                TunnelState.upBps.value = ((tx - lastTx) / 2).coerceAtLeast(0)
                TunnelState.downTotal.value = (rx - baseRx).coerceAtLeast(0)
                TunnelState.upTotal.value = (tx - baseTx).coerceAtLeast(0)
                lastRx = rx; lastTx = tx
            }
            TunnelState.downBps.value = 0
            TunnelState.upBps.value = 0
        }.apply { isDaemon = true; start() }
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
            while (!userStopped && generation == monitorGeneration) {
                Thread.sleep(3000)
                if (userStopped || generation != monitorGeneration) break
                if (reconnecting) continue
                if (EngineManager.isEngineAlive() && EngineManager.isTunAlive()) {
                    // A full minute of stability earns a fresh retry budget.
                    if (System.currentTimeMillis() - stableSince >= 60_000) {
                        reconnectAttempts = 0
                    }
                    continue
                }
                // A tunnel process died mid-session.
                if (Settings.getBool(this, "killSwitch", false) && tunInterface != null) {
                    // Kill switch: keep the TUN up so traffic is blocked
                    // (blackholed) instead of leaking onto the direct
                    // connection, and keep retrying the engines on the
                    // same TUN until the user disconnects manually.
                    reconnecting = true
                    TunnelState.connected.value = false
                    TunnelState.connecting.value = true
                    TunnelState.log("ERROR", "Tunnel dropped — kill switch blocking traffic, reconnecting…")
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
                    TunnelState.log("ERROR", "Tunnel process died — disconnecting (auto-reconnect is off)")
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
                TunnelState.log("WARN", "Tunnel process died — auto-reconnect attempt $attempt/5")
                TunnelState.connected.value = false
                stopTunnel()
                sleepInterruptible(2000L * attempt, generation)
                if (!userStopped) startTunnel()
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
        val config = configs.firstOrNull { it.id == selectedId } ?: configs.firstOrNull()
            ?: return false
        val socksPort = Settings.getInt(this, "localPort", 10808)
        if (!EngineManager.startEngine(
                this, config, socksPort,
                Settings.getBool(this, "lanSharing", false),
                Settings.getString(this, "dns1", "1.1.1.1"),
                Settings.getString(this, "dns2", "9.9.9.9"),
            )
        ) return false
        if (userStopped) { EngineManager.stopAll(); return false }
        if (!EngineManager.startTun2Socks(this, pfd, socksPort)) return false
        if (userStopped) { EngineManager.stopAll(); return false }
        TunnelState.connected.value = true
        TunnelState.connecting.value = false
        TunnelState.log("INFO", "Connected · ${config.name} via ${config.coreLabel}")
        startReconnectMonitor()
        startDiagnostics()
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

    private fun stopTunnel() {
        // Invalidate any in-flight reconnect loop: without this a manual
        // stop during backoff left `reconnecting` true and onStartCommand
        // silently rejected new starts (dead Connect/QS tile) for up to
        // the remaining backoff (30s kill switch / 10s auto-reconnect).
        reconnecting = false
        monitorGeneration++
        val wasActive = tunInterface != null ||
            TunnelState.connected.value || TunnelState.connecting.value
        EngineManager.stopAll()
        runCatching { tunInterface?.close() }
        tunInterface = null
        TunnelState.connected.value = false
        TunnelState.connecting.value = false
        // stopTunnel runs again from onDestroy after a normal stop;
        // only log the disconnect once.
        if (wasActive) TunnelState.log("WARN", "Disconnected")
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() {
        stopTunnel()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

    private fun startForegroundNotification(name: String) {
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
            .setContentTitle("NexTunnel connected")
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
