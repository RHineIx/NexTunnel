package app.nextunnel.engine

import android.content.Context
import app.nextunnel.model.Protocol
import app.nextunnel.model.TunnelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.update

data class LogLine(val level: String, val time: String, val message: String, val id: Long = nextLogId.incrementAndGet(), val liveKey: String? = null)

private val nextLogId = AtomicLong()

object TunnelState {
    val connected = MutableStateFlow(false)
    val connecting = MutableStateFlow(false)
    // Kill switch holding the TUN with engines down: traffic is
    // blocked, not leaked, until reconnect or manual disconnect.
    val blocked = MutableStateFlow(false)
    val activeName = MutableStateFlow("")
    val logs = MutableStateFlow<List<LogLine>>(emptyList())
    // Logs are opt-in (Settings, default off) to keep the app light:
    // when disabled, log() is a no-op and nothing is retained.
    @Volatile var logsEnabled = false

    private fun redact(raw: String): String = raw
        .replace(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"), "•••")
        // user:pass@ credentials in URLs
        .replace(Regex("(?i)([a-z][a-z0-9+.-]*://)[^/@\\s]+@"), "$1•••@")
        .replace(Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?\\b"), "•••")
        // IPv6 literals (bracketed or bare with at least two colons)
        .replace(Regex("\\[[0-9a-fA-F:]+](:\\d+)?"), "•••")
        .replace(Regex("(?i)\\b(?:[0-9a-f]{0,4}:){2,}[0-9a-f]{0,4}\\b"), "•••")
        // Any hostname-shaped token can identify a locked server.
        .replace(Regex("(?i)\\b[a-z0-9-]+(\\.[a-z0-9-]+)+\\.[a-z]{2,}\\b(:\\d+)?"), "•••")

    fun log(level: String, rawMessage: String) {
        if (!logsEnabled) return
        val message = redact(rawMessage)
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = LogLine(level, time, message)
        logs.update { (it + entry).takeLast(1000) }
    }

    /** Live counter line: repeats update the same entry in place. */
    fun logLive(key: String, level: String, rawMessage: String) {
        if (!logsEnabled) return
        val message = redact(rawMessage)
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logs.update { list ->
            val idx = list.indexOfLast { it.liveKey == key }
            if (idx >= 0) {
                list.toMutableList().also { it[idx] = it[idx].copy(level = level, message = message) }
            } else {
                (list + LogLine(level, time, message, liveKey = key)).takeLast(1000)
            }
        }
    }

    fun clearLogs() { logs.value = emptyList() }
}

object EngineManager {
    // Serializes start/stop so a stop racing a start cannot orphan a
    // process or kill the newer session's engine.
    private val stateLock = Any()
    @Volatile private var engineProcess: Process? = null
    private val tproxy = hev.htproxy.TProxyService()
    @Volatile private var dnsttProcess: Process? = null
    @Volatile private var hevConfigFile: java.io.File? = null
    /** SOCKS port bound to the current session; probes must use this,
     *  not a Settings value the user may have changed mid-session. */
    @Volatile var sessionSocksPort: Int = 10808
        private set
    // Set by a stop command so a readiness wait aborts at once
    // instead of holding the engine lock for the full timeout.
    @Volatile private var startInterrupted = false
    fun interruptStart() { startInterrupted = true }

    /** Transports the legacy core cannot parse; fail before TUN. */
    fun unsupportedReason(config: TunnelConfig): String? {
        if (config.security != app.nextunnel.model.Security.NONE) return null
        val network = config.network.ifBlank { "tcp" }
        return when {
            network == "xhttp" || network == "httpupgrade" ->
                "Transport $network needs TLS (legacy core cannot run it with security=none)"
            network == "tcp" && config.headerType == "http" ->
                "TCP header type http needs TLS (legacy core cannot run it with security=none)"
            else -> null
        }
    }

    // Per-session credentials for the loopback SOCKS inbound. Generated
    // on every engine start so no other app can use the tunnel through
    // 127.0.0.1 or squat the port and impersonate the engine.
    @Volatile var socksUser: String = ""
        private set
    @Volatile var socksPass: String = ""
        private set

    private fun newSessionCredentials() {
        val rnd = java.security.SecureRandom()
        fun token(bytes: Int): String {
            val b = ByteArray(bytes); rnd.nextBytes(b)
            return android.util.Base64.encodeToString(
                b, android.util.Base64.URL_SAFE or
                    android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
            )
        }
        socksUser = "nex" + token(9)
        socksPass = token(18)
    }

    fun nativeLib(ctx: Context, name: String): File =
        File(ctx.applicationInfo.nativeLibraryDir, name)

    /** Starts the core engine (legacy/modern/ssh) with a local SOCKS inbound. */
    fun startEngine(ctx: Context, config: TunnelConfig, socksPort: Int, dns1: String = "1.1.1.1", dns2: String = "9.9.9.9"): Boolean =
        synchronized(stateLock) { startEngineLocked(ctx, config, socksPort, dns1, dns2) }

    private fun startEngineLocked(ctx: Context, config: TunnelConfig, socksPort: Int, dns1: String, dns2: String): Boolean {
        startInterrupted = false
        stopAllLocked()
        sessionSocksPort = socksPort
        unsupportedReason(config)?.let {
            TunnelState.log("ERROR", it)
            return false
        }
        // Sweep a hev config (session password) left by a crashed run.
        runCatching { java.io.File(ctx.filesDir, "hev-tunnel.yml").delete() }
        newSessionCredentials()
        val isSsh = config.protocol == Protocol.SSH || config.protocol == Protocol.SSH_DNSTT
        var effective = config
        if (config.protocol == Protocol.SSH_DNSTT) {
            val dnsttPort = startDnstt(ctx, config)
            if (dnsttPort <= 0) return false
            effective = config.copy(server = "127.0.0.1", port = dnsttPort, injectMode = "direct")
        }
        val json = if (isSsh) ConfigBuilder.sshJson(
            effective, socksPort, socksUser, socksPass,
            knownHostsFile = java.io.File(ctx.filesDir, "ssh-known-hosts.txt").absolutePath,
        )
        else ConfigBuilder.xrayJson(config, socksPort, dns1, dns2, socksUser, socksPass)
        // Clean leftovers from older versions; the config itself is fed
        // to the engine over stdin and never written to disk.
        ctx.filesDir.listFiles { f ->
            f.name.startsWith("active-config") && f.name.endsWith(".json")
        }?.forEach { runCatching { it.delete() } }
        val bin = nativeLib(ctx, config.engineLib)
        if (!bin.exists()) {
            TunnelState.log("ERROR", "Engine binary missing: ${config.engineLib}")
            return false
        }
        TunnelState.log("INFO", "Starting ${config.coreLabel} (${config.engineLib})")
                return try {
            val pb = ProcessBuilder(bin.absolutePath, "-")
            pb.redirectErrorStream(true)
            pb.environment()["HOME"] = ctx.filesDir.absolutePath
            pb.environment()["TMPDIR"] = ctx.cacheDir.absolutePath
            val p = pb.start()
            engineProcess = p
            Thread {
                runCatching {
                    p.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
            }.apply { isDaemon = true }.start()
            Thread {
              try {
                // Aggregate repeated engine errors by kind into one live
                // counter line, closed after 30s quiet. Alternating line
                // shapes (with/without connection id) used to defeat the
                // old exact-match collapse and flood the log.
                data class Agg(var count: Int, val firstAt: Long, var lastAt: Long, val label: String)
                val aggs = mutableMapOf<String, Agg>()
                fun fmt(t: Long) = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(t))
                fun closeAgg(key: String, a: Agg) {
                    val secs = ((a.lastAt - a.firstAt) / 1000).coerceAtLeast(1)
                    TunnelState.logLive(key, "WARN", "${a.label} \u00d7${a.count} \u00b7 ${fmt(a.firstAt)}\u2013${fmt(a.lastAt)} (${secs}s) \u00b7 ended")
                }
                fun kindOf(line: String): Pair<String, String>? = when {
                    line.contains("network is unreachable", true) -> "unreachable" to "Network unreachable"
                    line.contains("i/o timeout", true) -> "iotimeout" to "Connection i/o timeout"
                    line.contains("bad handshake", true) -> "handshake" to "WebSocket bad handshake"
                    line.contains("cannot find the pending request", true) -> "dnspending" to "DNS late reply (harmless)"
                    line.contains("connection refused", true) -> "refused" to "Connection refused"
                    else -> null
                }
                var lastUnknownKey = ""
                var lastUnknownAt = 0L
                var unknownSuppressed = 0
                p.inputStream.bufferedReader().forEachLine { line ->
                    // Logs off: drain the pipe only, no regex/aggregation.
                    if (!TunnelState.logsEnabled) return@forEachLine
                    val now = System.currentTimeMillis()
                    // Close aggregates quiet for 30s.
                    val iter = aggs.entries.iterator()
                    while (iter.hasNext()) {
                        val (k, a) = iter.next()
                        if (now - a.lastAt > 30_000) { closeAgg(k, a); iter.remove() }
                    }
                    val kind = kindOf(line)
                    if (kind != null) {
                        val (key, label) = kind
                        val a = aggs.getOrPut(key) { Agg(0, now, now, label) }
                        a.count++; a.lastAt = now
                        TunnelState.logLive(key, if (key == "dnspending") "WARN" else "ERROR",
                            "$label \u00d7${a.count} \u00b7 since ${fmt(a.firstAt)} \u00b7 last ${fmt(now)}")
                    } else {
                        val level = when {
                            line.contains("ERROR", true) || line.contains("failed", true) -> "ERROR"
                            line.contains("WARN", true) -> "WARN"
                            line.contains("DEBUG", true) -> "DEBUG"
                            else -> "INFO"
                        }
                        val key = line.replace(Regex("\\[[0-9]+]"), "")
                            .replace(Regex("^\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2}:\\d{2} "), "")
                        if (key == lastUnknownKey && now - lastUnknownAt < 10_000) {
                            unknownSuppressed++; lastUnknownAt = now
                        } else {
                            if (unknownSuppressed > 0) {
                                TunnelState.log("WARN", "\u2026 previous engine line repeated $unknownSuppressed more time(s)")
                                unknownSuppressed = 0
                            }
                            lastUnknownKey = key; lastUnknownAt = now
                            TunnelState.log(level, line)
                        }
                    }
                }
                aggs.forEach { (k, a) -> closeAgg(k, a) }
                if (unknownSuppressed > 0) {
                    TunnelState.log("WARN", "\u2026 previous engine line repeated $unknownSuppressed more time(s)")
                }
              } catch (e: Exception) {
                // Stream closed because the process was destroyed: normal.
              }
                val code = runCatching { p.waitFor() }.getOrDefault(-1)
                if (engineProcess === p) {
                    // Unexpected exit: the service watchdog decides between
                    // auto-reconnect and a clean disconnect. Do not flip
                    // connected here or the watchdog would stand down.
                    TunnelState.log("WARN", "Engine exited (code $code)")
                }
            }.apply { isDaemon = true; start() }
            // Wait until the SOCKS inbound actually accepts (max ~12s);
            // fail fast if the engine process dies (bad config/server).
            val deadline = System.currentTimeMillis() + 12000
            var ready = false
            while (System.currentTimeMillis() < deadline) {
                if (!p.alive() || startInterrupted) break
                // Require a real SOCKS5 auth handshake with this
                // session's credentials: a plain TCP connect would also
                // succeed against a port-squatting app.
                if (socksAuthHandshake(socksPort)) { ready = true; break }
                Thread.sleep(100)
            }
            if (!ready) {
                TunnelState.log("ERROR", "Engine did not open SOCKS port $socksPort (check config/server, see logs above)")
                runCatching { p.destroy() }
                return false
            }
            TunnelState.log("INFO", "SOCKS inbound ready on 127.0.0.1:$socksPort")
            true
        } catch (e: Exception) {
            TunnelState.log("ERROR", "Engine start failed: ${e.message}")
            false
        }
    }

    /**
     * Starts hev-socks5-tunnel bridging the TUN interface to the local
     * SOCKS inbound. It runs in-process via JNI (no child process), so
     * the TUN fd is handed over directly. hev is a lightweight C
     * lwIP stack built for throughput; it replaces the Go/gVisor
     * tun2socks that capped speed.
     */
    fun startTun2Socks(
        ctx: Context,
        tunPfd: android.os.ParcelFileDescriptor,
        socksPort: Int,
    ): Boolean = synchronized(stateLock) { startTun2SocksLocked(ctx, tunPfd, socksPort) }

    private fun startTun2SocksLocked(
        ctx: Context,
        tunPfd: android.os.ParcelFileDescriptor,
        socksPort: Int,
    ): Boolean {
        return try {
            runCatching { File(ctx.filesDir, "hev-tunnel.yml").delete() }
            val config = File(ctx.filesDir, "hev-tunnel.yml").also { hevConfigFile = it }
            config.writeText(
                """
                tunnel:
                  mtu: 1400
                  ipv4: 172.19.0.1
                socks5:
                  port: $socksPort
                  address: 127.0.0.1
                  udp: 'udp'
                  username: '$socksUser'
                  password: '$socksPass'
                misc:
                  tcp-buffer-size: 65536
                  udp-recv-buffer-size: 1048576
                  connect-timeout: 10000
                  tcp-read-write-timeout: 300000
                  udp-read-write-timeout: 15000
                  log-level: warn
                  limit-nofile: 65535
                """.trimIndent(),
            )
            val ok = tproxy.TProxyStartService(config.absolutePath, tunPfd.fd)
            if (!ok) {
                TunnelState.log("ERROR", "hev-socks5-tunnel failed to start")
                return false
            }
            Thread.sleep(300)
            if (!tproxy.TProxyIsRunning()) {
                TunnelState.log("ERROR", "hev-socks5-tunnel exited immediately")
                return false
            }
            TunnelState.log("INFO", "hev-socks5-tunnel started (TUN fd → 127.0.0.1:$socksPort)")
            true
        } catch (e: Exception) {
            TunnelState.log("ERROR", "hev-socks5-tunnel start failed: ${e.message}")
            false
        }
    }

    /** Returns the random loopback port DNSTT listens on, or -1. */
    private fun startDnstt(ctx: Context, config: TunnelConfig): Int {
        val bin = nativeLib(ctx, "libnexdnstt.so")
        if (!bin.exists()) {
            TunnelState.log("ERROR", "DNSTT binary missing")
            return -1
        }
        if (config.dnsttDomain.isBlank() || config.dnsttPubKey.isBlank()) {
            TunnelState.log("ERROR", "DNSTT needs domain and public key")
            return -1
        }
        return try {
            // Random per-session port: a fixed known port could be
            // squatted or used by other apps to ride the DNSTT tunnel.
            val port = java.net.ServerSocket(0).use { it.localPort }
            val pb = ProcessBuilder(
                bin.absolutePath,
                "-udp", config.dnsServer.ifBlank { "8.8.8.8:53" },
                "-pubkey", config.dnsttPubKey,
                config.dnsttDomain,
                "127.0.0.1:$port",
            )
            pb.redirectErrorStream(true)
            val p = pb.start()
            dnsttProcess = p
            Thread {
                runCatching {
                    p.inputStream.bufferedReader().forEachLine { line ->
                        if (TunnelState.logsEnabled) TunnelState.log("DEBUG", "[dnstt] $line")
                    }
                }
            }.apply { isDaemon = true; start() }
            // Wait until it actually listens (bounded, interruptible).
            val deadline = System.currentTimeMillis() + 5000
            var listening = false
            while (System.currentTimeMillis() < deadline && !startInterrupted) {
                if (!p.alive()) break
                listening = runCatching {
                    java.net.Socket().use {
                        it.connect(java.net.InetSocketAddress("127.0.0.1", port), 200)
                        true
                    }
                }.getOrDefault(false)
                if (listening) break
                Thread.sleep(100)
            }
            if (!listening) {
                TunnelState.log("ERROR", "DNSTT did not start listening")
                runCatching { p.destroy() }
                if (dnsttProcess === p) dnsttProcess = null
                return -1
            }
            TunnelState.log("INFO", "DNSTT client started via ${config.dnsServer}")
            port
        } catch (e: Exception) {
            TunnelState.log("ERROR", "DNSTT start failed: ${e.message}")
            -1
        }
    }

    fun isEngineAlive(): Boolean = engineProcess?.alive() == true &&
        (dnsttProcess == null || dnsttProcess?.alive() == true)

    fun isTunAlive(): Boolean = runCatching { tproxy.TProxyIsRunning() }.getOrDefault(false)

    private fun readFully(inp: java.io.InputStream, n: Int): ByteArray? {
        val buf = ByteArray(n); var got = 0
        while (got < n) {
            val r = inp.read(buf, got, n - got)
            if (r < 0) return null
            got += r
        }
        return buf
    }

    /** SOCKS5 greeting + username/password auth with session credentials. */
    private fun socksAuthHandshake(socksPort: Int, existing: java.net.Socket? = null): Boolean {
        fun handshake(tcp: java.net.Socket): Boolean {
            tcp.soTimeout = 2000
            val out = tcp.getOutputStream(); val inp = tcp.getInputStream()
            out.write(byteArrayOf(0x05, 0x01, 0x02)); out.flush()
            val greet = readFully(inp, 2) ?: return false
            if (greet[0] != 0x05.toByte() || greet[1] != 0x02.toByte()) return false
            val user = socksUser.toByteArray(Charsets.UTF_8)
            val pass = socksPass.toByteArray(Charsets.UTF_8)
            out.write(byteArrayOf(0x01, user.size.toByte()) + user +
                byteArrayOf(pass.size.toByte()) + pass)
            out.flush()
            val auth = readFully(inp, 2) ?: return false
            return auth[1] == 0.toByte()
        }
        return try {
            if (existing != null) handshake(existing)
            else java.net.Socket().use { tcp ->
                tcp.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 400)
                handshake(tcp)
            }
        } catch (e: Exception) { false }
    }

    /** Real UDP test: SOCKS5 UDP ASSOCIATE + DNS query to 1.1.1.1 through the tunnel. */
    fun checkUdp(socksPort: Int): Boolean {
        return try {
            java.net.Socket().use { tcp ->
                tcp.soTimeout = 6000
                tcp.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 4000)
                val out = tcp.getOutputStream(); val inp = tcp.getInputStream()
                if (!socksAuthHandshake(socksPort, tcp)) return false
                // UDP ASSOCIATE
                out.write(byteArrayOf(0x05, 0x03, 0x00, 0x01, 0, 0, 0, 0, 0, 0)); out.flush()
                val head = readFully(inp, 4) ?: return false; if (head[1] != 0.toByte()) return false
                val addrLen = when (head[3].toInt()) { 1 -> 4; 4 -> 16; 3 -> inp.read().takeIf { it >= 0 } ?: return false; else -> return false }
                val addr = readFully(inp, addrLen) ?: return false
                val portBytes = readFully(inp, 2) ?: return false
                val relayPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
                val relayHost = if (addr.all { it == 0.toByte() }) "127.0.0.1"
                    else java.net.InetAddress.getByAddress(addr).hostAddress
                java.net.DatagramSocket().use { udp ->
                    udp.soTimeout = 6000
                    // DNS query: example.com A, id 0x1234, RD set
                    val dns = byteArrayOf(0x12,0x34, 0x01,0x00, 0,1, 0,0, 0,0, 0,0,
                        7,'e'.code.toByte(),'x'.code.toByte(),'a'.code.toByte(),'m'.code.toByte(),
                        'p'.code.toByte(),'l'.code.toByte(),'e'.code.toByte(),
                        3,'c'.code.toByte(),'o'.code.toByte(),'m'.code.toByte(), 0, 0,1, 0,1)
                    // SOCKS UDP header: RSV(2) FRAG(1) ATYP=1 1.1.1.1:53
                    val packet = byteArrayOf(0,0,0,1, 1,1,1,1, 0,53) + dns
                    udp.send(java.net.DatagramPacket(packet, packet.size,
                        java.net.InetAddress.getByName(relayHost), relayPort))
                    val buf = ByteArray(2048)
                    val resp = java.net.DatagramPacket(buf, buf.size)
                    udp.receive(resp)
                    // Parse the SOCKS UDP header (address type varies),
                    // then require our DNS id with QR set.
                    val dnsOff = when (buf[3].toInt()) {
                        1 -> 10
                        4 -> 22
                        3 -> 7 + (buf[4].toInt() and 0xFF)
                        else -> -1
                    }
                    dnsOff > 0 && resp.length > dnsOff + 12 &&
                        buf[dnsOff] == 0x12.toByte() && buf[dnsOff + 1] == 0x34.toByte() &&
                        (buf[dnsOff + 2].toInt() and 0x80) != 0
                }
            }
        } catch (e: Exception) {
            TunnelState.log("DEBUG", "UDP check error: ${e.message}")
            false
        }
    }

    /**
     * Upstream health probe: SOCKS5 CONNECT to a stable anycast
     * address through the tunnel. Engine-process liveness alone cannot
     * tell a dead carrier/server path from a healthy one (the local
     * inbound answers either way); a completed CONNECT proves the
     * whole path. IP literal, so no DNS is involved.
     */
    fun probeUpstream(socksPort: Int): Boolean {
        // One anycast target can be blocked/routed oddly by a server;
        // only declare the path dead when every target fails.
        val targets = listOf(
            byteArrayOf(1, 1, 1, 1),
            byteArrayOf(9, 9, 9, 9),
            byteArrayOf(8, 8, 8, 8),
        )
        // Parallel with one overall deadline: sequential probing of
        // three dead targets delayed expiry enforcement by ~18s.
        val results = java.util.concurrent.ConcurrentLinkedQueue<Boolean>()
        val threads = targets.map { ip ->
            Thread { results.add(probeTarget(socksPort, ip)) }
                .apply { isDaemon = true; start() }
        }
        val deadline = System.currentTimeMillis() + 6000
        for (t in threads) {
            val wait = deadline - System.currentTimeMillis()
            if (wait <= 0) break
            t.join(wait)
            if (results.contains(true)) return true
        }
        return results.contains(true)
    }

    private fun probeTarget(socksPort: Int, ip: ByteArray): Boolean {
        return try {
            java.net.Socket().use { tcp ->
                tcp.soTimeout = 2500
                tcp.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 2000)
                if (!socksAuthHandshake(socksPort, tcp)) return false
                val out = tcp.getOutputStream(); val inp = tcp.getInputStream()
                // CONNECT 1.1.1.1:443
                out.write(byteArrayOf(0x05, 0x01, 0x00, 0x01) + ip + byteArrayOf(0x01, 0xBB.toByte()))
                out.flush()
                fun readFully(n: Int): ByteArray? {
                    val buf = ByteArray(n); var got = 0
                    while (got < n) {
                        val r = inp.read(buf, got, n - got)
                        if (r < 0) return null
                        got += r
                    }
                    return buf
                }
                val head = readFully(4) ?: return false
                if (head[0] != 0x05.toByte() || head[1] != 0.toByte()) return false
                val addrLen = when (head[3].toInt()) {
                    1 -> 4; 4 -> 16
                    3 -> inp.read().takeIf { it >= 0 } ?: return false
                    else -> return false
                }
                readFully(addrLen + 2) != null
            }
        } catch (e: Exception) {
            false
        }
    }

    fun stopAll() = synchronized(stateLock) { stopAllLocked() }

    private fun stopAllLocked() {
        // Null the references before destroying so the reader threads can
        // tell an intentional stop from an unexpected exit.
        val dnstt = dnsttProcess; dnsttProcess = null
        val engine = engineProcess; engineProcess = null
        runCatching { tproxy.TProxyStopService() }
        // Wait for exit (bounded) so an orphan cannot keep holding the
        // SOCKS port and serve the old config into the next session.
        listOfNotNull(dnstt, engine).forEach { proc ->
            runCatching {
                proc.destroy()
                val deadline = System.currentTimeMillis() + 2000
                while (proc.alive() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(50)
                }
                if (proc.alive()) {
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        runCatching { proc.destroyForcibly() }
                    }
                    // Wait briefly so an immediate restart does not
                    // collide with a port the corpse still holds.
                    val killDeadline = System.currentTimeMillis() + 1000
                    while (proc.alive() && System.currentTimeMillis() < killDeadline) {
                        Thread.sleep(50)
                    }
                }
            }
        }
        socksUser = ""; socksPass = ""
        // The hev config carries the session password: remove at rest.
        runCatching { hevConfigFile?.delete() }; hevConfigFile = null
    }
}

/** Process.isAlive needs API 26; this works from minSdk 24. */
private fun Process.alive(): Boolean = try {
    exitValue()
    false
} catch (e: IllegalThreadStateException) {
    true
}
