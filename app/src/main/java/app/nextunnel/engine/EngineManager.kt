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

data class LogLine(val level: String, val time: String, val message: String, val id: Long = nextLogId.incrementAndGet())

private val nextLogId = AtomicLong()

object TunnelState {
    val connected = MutableStateFlow(false)
    val connecting = MutableStateFlow(false)
    val activeName = MutableStateFlow("")
    val logs = MutableStateFlow<List<LogLine>>(emptyList())
    // Diagnostics (sampled by the VPN service from TrafficStats).
    val downBps = MutableStateFlow(0L)
    val upBps = MutableStateFlow(0L)
    val downTotal = MutableStateFlow(0L)
    val upTotal = MutableStateFlow(0L)
    val sessionStartMs = MutableStateFlow(0L)

    fun log(level: String, message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = LogLine(level, time, message)
        logs.update { (it + entry).takeLast(1000) }
    }

    fun clearLogs() { logs.value = emptyList() }
}

object EngineManager {
    private var engineProcess: Process? = null
    private var tunProcess: Process? = null
    private var dnsttProcess: Process? = null

    fun nativeLib(ctx: Context, name: String): File =
        File(ctx.applicationInfo.nativeLibraryDir, name)

    /** Starts the core engine (legacy/modern/ssh) with a local SOCKS inbound. */
    fun startEngine(ctx: Context, config: TunnelConfig, socksPort: Int, lanSharing: Boolean, dns1: String = "1.1.1.1", dns2: String = "9.9.9.9"): Boolean {
        stopAll()
        val isSsh = config.protocol == Protocol.SSH || config.protocol == Protocol.SSH_DNSTT
        var effective = config
        if (config.protocol == Protocol.SSH_DNSTT) {
            if (!startDnstt(ctx, config)) return false
            effective = config.copy(server = "127.0.0.1", port = 7300, injectMode = "direct")
        }
        val json = if (isSsh) ConfigBuilder.sshJson(effective, socksPort, lanSharing)
        else ConfigBuilder.xrayJson(config, socksPort, lanSharing, dns1, dns2)
        val configFile = File(ctx.filesDir, "active-config.json")
        configFile.writeText(json)
        val bin = nativeLib(ctx, config.engineLib)
        if (!bin.exists()) {
            TunnelState.log("ERROR", "Engine binary missing: ${config.engineLib}")
            return false
        }
        TunnelState.log("INFO", "Starting ${config.coreLabel} (${config.engineLib})")
        TunnelState.log("DEBUG", "Config written: ${configFile.absolutePath}")
        return try {
            val pb = ProcessBuilder(bin.absolutePath, configFile.absolutePath)
            pb.redirectErrorStream(true)
            pb.environment()["HOME"] = ctx.filesDir.absolutePath
            pb.environment()["TMPDIR"] = ctx.cacheDir.absolutePath
            val p = pb.start()
            engineProcess = p
            Thread {
              try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    val level = when {
                        line.contains("ERROR", true) || line.contains("failed", true) -> "ERROR"
                        line.contains("WARN", true) -> "WARN"
                        line.contains("DEBUG", true) -> "DEBUG"
                        else -> "INFO"
                    }
                    TunnelState.log(level, line)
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
                try {
                    java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 400) }
                    ready = true; break
                } catch (e: Exception) { Thread.sleep(300) }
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
     * Starts tun2socks bridging the TUN interface to the local SOCKS
     * inbound. Android closes inherited fds in child processes, so the
     * TUN fd is sent to our wrapper over a Unix socket (SCM_RIGHTS).
     */
    fun startTun2Socks(
        ctx: Context,
        tunPfd: android.os.ParcelFileDescriptor,
        socksPort: Int,
    ): Boolean {
        val bin = nativeLib(ctx, "libnextun2socks.so")
        if (!bin.exists()) {
            TunnelState.log("ERROR", "tun2socks binary missing")
            return false
        }
        val sockFile = File(ctx.filesDir, "tun2socks.sock")
        sockFile.delete()
        return try {
            val pb = ProcessBuilder(
                bin.absolutePath,
                "--proxy", "socks5://127.0.0.1:$socksPort",
                "--mtu", "1500",
                "--sock", sockFile.absolutePath,
            )
            pb.redirectErrorStream(true)
            pb.environment()["HOME"] = ctx.filesDir.absolutePath
            val p = pb.start()
            tunProcess = p
            Thread {
                runCatching {
                    p.inputStream.bufferedReader().forEachLine { line ->
                        val level = if (line.contains("fatal", true) ||
                            line.contains("error", true)
                        ) "ERROR" else "INFO"
                        TunnelState.log(level, "[tun2socks] $line")
                    }
                }
                val code = runCatching { p.waitFor() }.getOrDefault(-1)
                if (tunProcess === p && TunnelState.connected.value) {
                    // Died mid-session: without this the VPN looks connected
                    // while all traffic blackholes. The service watchdog
                    // reacts (reconnect or clean disconnect).
                    TunnelState.log("ERROR", "tun2socks exited unexpectedly (code $code)")
                }
            }.apply { isDaemon = true; start() }

            // Wait for the wrapper's Unix socket, then send the TUN fd.
            val deadline = System.currentTimeMillis() + 5000
            while (!sockFile.exists() && p.alive() &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(50)
            }
            if (!p.alive() || !sockFile.exists()) {
                TunnelState.log("ERROR", "tun2socks wrapper did not start (see logs above)")
                return false
            }
            android.net.LocalSocket().use { socket ->
                socket.connect(
                    android.net.LocalSocketAddress(
                        sockFile.absolutePath,
                        android.net.LocalSocketAddress.Namespace.FILESYSTEM,
                    ),
                )
                socket.setFileDescriptorsForSend(arrayOf(tunPfd.fileDescriptor))
                socket.outputStream.write(0)
                socket.outputStream.flush()
            }
            Thread.sleep(600)
            if (!p.alive()) {
                TunnelState.log("ERROR", "tun2socks exited immediately (see logs above)")
                return false
            }
            TunnelState.log("INFO", "tun2socks started (TUN fd sent → 127.0.0.1:$socksPort)")
            true
        } catch (e: Exception) {
            TunnelState.log("ERROR", "tun2socks start failed: ${e.message}")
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

    fun isEngineAlive(): Boolean = engineProcess?.alive() == true

    fun isTunAlive(): Boolean = tunProcess?.alive() == true

    /** Real UDP test: SOCKS5 UDP ASSOCIATE + DNS query to 1.1.1.1 through the tunnel. */
    fun checkUdp(socksPort: Int): Boolean {
        return try {
            java.net.Socket().use { tcp ->
                tcp.soTimeout = 6000
                tcp.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 4000)
                val out = tcp.getOutputStream(); val inp = tcp.getInputStream()
                out.write(byteArrayOf(0x05, 0x01, 0x00)); out.flush()
                val greet = ByteArray(2); if (inp.read(greet) != 2 || greet[1] != 0.toByte()) return false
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

    fun stopAll() {
        // Null the references before destroying so the reader threads can
        // tell an intentional stop from an unexpected exit.
        val dnstt = dnsttProcess; dnsttProcess = null
        val tun = tunProcess; tunProcess = null
        val engine = engineProcess; engineProcess = null
        dnstt?.let { runCatching { it.destroy() } }
        tun?.let { runCatching { it.destroy() } }
        engine?.let { runCatching { it.destroy() } }
    }
}

/** Process.isAlive needs API 26; this works from minSdk 24. */
private fun Process.alive(): Boolean = try {
    exitValue()
    false
} catch (e: IllegalThreadStateException) {
    true
}
