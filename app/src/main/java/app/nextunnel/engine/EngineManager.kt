package app.nextunnel.engine

import android.content.Context
import app.nextunnel.model.Protocol
import app.nextunnel.model.TunnelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    fun log(level: String, rawMessage: String) {
        if (!logsEnabled) return
        // Engine lines can contain server IPs/hosts/UUIDs (locked configs
        // included); redact before retention so copy/export cannot leak.
        val message = rawMessage
            .replace(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"), "•••")
            .replace(Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?\\b"), "•••")
            // Hostnames/SNI can identify a locked config's server.
            .replace(
                Regex("(?i)\\b[a-z0-9-]+(\\.[a-z0-9-]+)+\\.(com|net|org|io|online|site|xyz|top|info|me|co|app|dev|cloud|link|live|pro|ir|iq)\\b(:\\d+)?"),
                "•••",
            )
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = LogLine(level, time, message)
        logs.update { (it + entry).takeLast(1000) }
    }

    /** Live counter line: repeats update the same entry in place. */
    fun logLive(key: String, level: String, message: String) {
        if (!logsEnabled) return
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
    private var engineProcess: Process? = null
    private val tproxy = hev.htproxy.TProxyService()
    private var dnsttProcess: Process? = null
    private var hevConfigFile: java.io.File? = null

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
    fun startEngine(ctx: Context, config: TunnelConfig, socksPort: Int, dns1: String = "1.1.1.1", dns2: String = "9.9.9.9"): Boolean {
        stopAll()
        newSessionCredentials()
        val isSsh = config.protocol == Protocol.SSH || config.protocol == Protocol.SSH_DNSTT
        var effective = config
        if (config.protocol == Protocol.SSH_DNSTT) {
            if (!startDnstt(ctx, config)) return false
            effective = config.copy(server = "127.0.0.1", port = 7300, injectMode = "direct")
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
                if (!p.alive()) break
                // Require a real SOCKS5 auth handshake with this
                // session's credentials: a plain TCP connect would also
                // succeed against a port-squatting app.
                if (socksAuthHandshake(socksPort)) { ready = true; break }
                Thread.sleep(300)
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
    ): Boolean {
        return try {
            val config = File(ctx.filesDir, "hev-tunnel.yml").also { hevConfigFile = it }
            config.writeText(
                """
                tunnel:
                  mtu: 1500
                  ipv4: 172.19.0.1
                  icmp: 'reply'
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
                  udp-read-write-timeout: 60000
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

    private fun startDnstt(ctx: Context, config: TunnelConfig): Boolean {
        val bin = nativeLib(ctx, "libnexdnstt.so")
        if (!bin.exists()) {
            TunnelState.log("ERROR", "DNSTT binary missing")
            return false
        }
        if (config.dnsttDomain.isBlank() || config.dnsttPubKey.isBlank()) {
            TunnelState.log("ERROR", "DNSTT needs domain and public key")
            return false
        }
        return try {
            val pb = ProcessBuilder(
                bin.absolutePath,
                "-udp", config.dnsServer.ifBlank { "8.8.8.8:53" },
                "-pubkey", config.dnsttPubKey,
                config.dnsttDomain,
                "127.0.0.1:7300",
            )
            pb.redirectErrorStream(true)
            val p = pb.start()
            dnsttProcess = p
            Thread {
                runCatching {
                    p.inputStream.bufferedReader().forEachLine { line ->
                        TunnelState.log("DEBUG", "[dnstt] $line")
                    }
                }
            }.apply { isDaemon = true; start() }
            TunnelState.log("INFO", "DNSTT client started via ${config.dnsServer}")
            Thread.sleep(800)
            true
        } catch (e: Exception) {
            TunnelState.log("ERROR", "DNSTT start failed: ${e.message}")
            false
        }
    }

    fun isEngineAlive(): Boolean = engineProcess?.alive() == true &&
        (dnsttProcess == null || dnsttProcess?.alive() == true)

    fun isTunAlive(): Boolean = runCatching { tproxy.TProxyIsRunning() }.getOrDefault(false)

    /** SOCKS5 greeting + username/password auth with session credentials. */
    private fun socksAuthHandshake(socksPort: Int, existing: java.net.Socket? = null): Boolean {
        fun handshake(tcp: java.net.Socket): Boolean {
            tcp.soTimeout = 2000
            val out = tcp.getOutputStream(); val inp = tcp.getInputStream()
            out.write(byteArrayOf(0x05, 0x01, 0x02)); out.flush()
            val greet = ByteArray(2)
            if (inp.read(greet) != 2 || greet[0] != 0x05.toByte() ||
                greet[1] != 0x02.toByte()) return false
            val user = socksUser.toByteArray(Charsets.UTF_8)
            val pass = socksPass.toByteArray(Charsets.UTF_8)
            out.write(byteArrayOf(0x01, user.size.toByte()) + user +
                byteArrayOf(pass.size.toByte()) + pass)
            out.flush()
            val auth = ByteArray(2)
            return inp.read(auth) == 2 && auth[1] == 0.toByte()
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
                val head = ByteArray(4); if (inp.read(head) != 4 || head[1] != 0.toByte()) return false
                val addrLen = when (head[3].toInt()) { 1 -> 4; 4 -> 16; else -> inp.read() }
                val addr = ByteArray(addrLen); inp.read(addr)
                val portBytes = ByteArray(2); inp.read(portBytes)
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
                    val buf = ByteArray(512)
                    val resp = java.net.DatagramPacket(buf, buf.size)
                    udp.receive(resp)
                    resp.length > 10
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
        return try {
            java.net.Socket().use { tcp ->
                tcp.soTimeout = 4000
                tcp.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 2000)
                if (!socksAuthHandshake(socksPort, tcp)) return false
                val out = tcp.getOutputStream(); val inp = tcp.getInputStream()
                // CONNECT 1.1.1.1:443
                out.write(byteArrayOf(0x05, 0x01, 0x00, 0x01, 1, 1, 1, 1, 0x01, 0xBB.toByte()))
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

    fun stopAll() {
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
                }
            }
        }
        socksUser = ""; socksPass = ""
        // The hev config carries the session password: remove at rest.
        runCatching { hevConfigFile?.delete() }
    }
}

/** Process.isAlive needs API 26; this works from minSdk 24. */
private fun Process.alive(): Boolean = try {
    exitValue()
    false
} catch (e: IllegalThreadStateException) {
    true
}
