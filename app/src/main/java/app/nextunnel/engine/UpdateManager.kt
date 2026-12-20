package app.nextunnel.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class UpdateInfo(
    val version: String,
    val apkUrl: String,
    val pageUrl: String,
    val sha256Url: String = "",
)

/**
 * Session credentials for the local SOCKS inbound, once EngineManager
 * generates them per session. EngineManager should assign
 * [UpdateManager.socksCredentialsProvider] when a session starts (and clear
 * it on stop); until then this stays null and the proxy is used without
 * authentication, matching the current engine behaviour.
 */
fun interface SocksCredentialsProvider {
    /** (username, password) for the running session, or null if none. */
    fun credentials(): Pair<String, String>?
}

object UpdateManager {
    private const val LATEST =
        "https://api.github.com/repos/RHineIx/NexTunnel/releases/latest"

    /** Release signing certificate SHA-256; an update must match exactly. */
    private const val RELEASE_CERT_SHA256 =
        "0e5a42e86e264405e55937c4fca5ebb9fb77227ffb45516fb7691dadd8b90aa5"

    private val ALLOWED_HOSTS = setOf("api.github.com", "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    @Volatile
    var socksCredentialsProvider: SocksCredentialsProvider? =
        SocksCredentialsProvider {
            val user = EngineManager.socksUser
            val pass = EngineManager.socksPass
            if (user.isEmpty() || pass.isEmpty()) null else user to pass
        }

    // ---- download state -------------------------------------------------

    private class DownloadState(val info: UpdateInfo, val file: File) {
        @Volatile var progress: Int = -2 // -2 running/unknown, -1 failed, 0..100
        @Volatile var cancelled: Boolean = false
        @Volatile var verified: Boolean = false
        @Volatile var error: String? = null
    }

    private val downloads = ConcurrentHashMap<Long, DownloadState>()
    private val nextId = AtomicLong(System.currentTimeMillis())

    // ---- transport ------------------------------------------------------
    // Manual HTTPS client. Android's HttpURLConnection cannot do SOCKS5
    // username/password auth, and the local SOCKS inbound requires the
    // per-session credentials, so the handshake is done by hand here.
    // When the tunnel is up, requests go through 127.0.0.1:localPort with
    // those credentials (the app itself is excluded from the VPN, so a
    // direct request would leave on the carrier network, which blocks
    // GitHub for this user; never fall back to direct while connected).
    // When disconnected, a direct TLS socket is used.

    private class HttpResponse(
        val status: Int,
        val headers: Map<String, String>,
        val body: InputStream,
        private val socket: Socket,
    ) : Closeable {
        val contentLength: Long =
            headers["content-length"]?.toLongOrNull() ?: -1L
        override fun close() {
            runCatching { body.close() }
            runCatching { socket.close() }
        }
    }

    /** GET following up to 5 redirects, validating every hop's host. */
    private fun httpGet(
        context: Context,
        start: URL,
        accept: String = "*/*",
    ): HttpResponse {
        var url = start
        repeat(6) {
            require(isAllowedUrl(url.toString())) {
                "URL host not allowed: ${url.host}"
            }
            val resp = httpGetOnce(context, url, accept)
            if (resp.status in 301..308 && resp.status != 304) {
                val location = resp.headers["location"]
                resp.close()
                if (location.isNullOrEmpty()) error("Redirect without Location")
                url = URL(url, location)
            } else {
                return resp
            }
        }
        error("Too many redirects")
    }

    private fun httpGetOnce(
        context: Context,
        url: URL,
        accept: String,
    ): HttpResponse {
        val host = url.host
        val port = if (url.port > 0) url.port else 443
        val raw = if (TunnelState.connected.value) {
            val localPort =
                app.nextunnel.data.Settings.getInt(context, "localPort", 10808)
            socksConnect(localPort, host, port)
        } else {
            Socket().apply {
                connect(InetSocketAddress(host, port), 10_000)
            }
        }
        try {
            raw.soTimeout = 30_000
            val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(raw, host, port, true) as SSLSocket
            tls.sslParameters = tls.sslParameters.apply {
                endpointIdentificationAlgorithm = "HTTPS"
                serverNames = listOf(
                    javax.net.ssl.SNIHostName(host),
                )
            }
            tls.startHandshake()
            val path = buildString {
                append(url.path.ifEmpty { "/" })
                if (!url.query.isNullOrEmpty()) append('?').append(url.query)
            }
            val request = buildString {
                append("GET ").append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(host).append("\r\n")
                append("User-Agent: NexTunnel\r\n")
                append("Accept: ").append(accept).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            tls.outputStream.write(request.toByteArray(Charsets.US_ASCII))
            tls.outputStream.flush()

            val input = BufferedInputStream(tls.inputStream)
            val statusLine = readLine(input)
                ?: error("Empty response from $host")
            val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                ?: error("Malformed status line: $statusLine")
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] =
                        line.substring(idx + 1).trim()
                }
            }
            val body: InputStream = when {
                headers["transfer-encoding"]
                    ?.contains("chunked", ignoreCase = true) == true ->
                    ChunkedInputStream(input, tls)
                else -> {
                    val len = headers["content-length"]?.toLongOrNull()
                    if (len != null) LengthInputStream(input, len, tls)
                    else CloseSocketInputStream(input, tls)
                }
            }
            return HttpResponse(status, headers, body, tls)
        } catch (e: Exception) {
            runCatching { raw.close() }
            throw e
        }
    }

    /** SOCKS5 CONNECT (domain form) through the authenticated inbound. */
    private fun socksConnect(localPort: Int, host: String, port: Int): Socket {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress("127.0.0.1", localPort), 10_000)
            socket.soTimeout = 15_000
            val out = socket.outputStream
            val inp = socket.inputStream
            fun readFully(n: Int): ByteArray {
                val buf = ByteArray(n)
                var off = 0
                while (off < n) {
                    val r = inp.read(buf, off, n - off)
                    if (r < 0) throw IOException("SOCKS connection closed")
                    off += r
                }
                return buf
            }
            val creds = socksCredentialsProvider?.credentials()
            if (creds != null) {
                out.write(byteArrayOf(0x05, 0x01, 0x02)); out.flush()
                val greet = readFully(2)
                if (greet[0] != 0x05.toByte() || greet[1] != 0x02.toByte()) {
                    throw IOException("SOCKS auth method rejected")
                }
                val user = creds.first.toByteArray(Charsets.UTF_8)
                val pass = creds.second.toByteArray(Charsets.UTF_8)
                out.write(
                    byteArrayOf(0x01, user.size.toByte()) + user +
                        byteArrayOf(pass.size.toByte()) + pass,
                )
                out.flush()
                val auth = readFully(2)
                if (auth[1] != 0.toByte()) {
                    throw IOException("SOCKS authentication failed")
                }
            } else {
                out.write(byteArrayOf(0x05, 0x01, 0x00)); out.flush()
                val greet = readFully(2)
                if (greet[0] != 0x05.toByte() || greet[1] != 0.toByte()) {
                    throw IOException("SOCKS no-auth rejected")
                }
            }
            val hostBytes = host.toByteArray(Charsets.UTF_8)
            if (hostBytes.size > 255) throw IOException("Host name too long")
            out.write(
                byteArrayOf(0x05, 0x01, 0x00, 0x03, hostBytes.size.toByte()) +
                    hostBytes +
                    byteArrayOf((port shr 8).toByte(), port.toByte()),
            )
            out.flush()
            val head = readFully(4)
            if (head[0] != 0x05.toByte() || head[1] != 0.toByte()) {
                throw IOException("SOCKS connect failed (${head[1]})")
            }
            val addrLen = when (head[3].toInt()) {
                1 -> 4
                4 -> 16
                3 -> readFully(1)[0].toInt() and 0xFF
                else -> throw IOException("SOCKS bad address type")
            }
            readFully(addrLen + 2)
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                    sb.deleteCharAt(sb.length - 1)
                }
                return sb.toString()
            }
            sb.append(b.toChar())
            if (sb.length > 8192) throw IOException("HTTP line too long")
        }
    }

    /** Body stream that closes the socket when closed. */
    private open class CloseSocketInputStream(
        private val input: InputStream,
        private val socket: Socket,
    ) : InputStream() {
        override fun read(): Int = input.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            input.read(b, off, len)
        override fun close() {
            runCatching { input.close() }
            runCatching { socket.close() }
        }
    }

    private class LengthInputStream(
        input: InputStream,
        private var remaining: Long,
        socket: Socket,
    ) : CloseSocketInputStream(input, socket) {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val r = super.read()
            if (r >= 0) remaining--
            return r
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val r = super.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (r > 0) remaining -= r
            return r
        }
    }

    private class ChunkedInputStream(
        private val input: BufferedInputStream,
        socket: Socket,
    ) : CloseSocketInputStream(input, socket) {
        private var chunkRemaining = 0L
        private var finished = false

        private fun nextChunk(): Boolean {
            // Consume trailing CRLF of the previous chunk.
            val line = readChunkLine() ?: return false
            val size = line.substringBefore(';').trim()
                .toLongOrNull(16) ?: throw IOException("Bad chunk size: $line")
            if (size == 0L) {
                // Trailer headers until empty line.
                while (true) {
                    val trailer = readChunkLine() ?: break
                    if (trailer.isEmpty()) break
                }
                finished = true
                return false
            }
            chunkRemaining = size
            return true
        }

        private fun readChunkLine(): String? {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b < 0) return if (sb.isEmpty()) null else sb.toString()
                if (b == '\n'.code) {
                    if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                        sb.deleteCharAt(sb.length - 1)
                    }
                    return sb.toString()
                }
                sb.append(b.toChar())
                if (sb.length > 8192) throw IOException("Chunk line too long")
            }
        }

        override fun read(): Int {
            val one = ByteArray(1)
            val n = read(one, 0, 1)
            return if (n < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (finished) return -1
            if (chunkRemaining == 0L) {
                if (!nextChunk()) return -1
            }
            val toRead = minOf(len.toLong(), chunkRemaining).toInt()
            val n = input.read(b, off, toRead)
            if (n < 0) {
                finished = true
                return -1
            }
            chunkRemaining -= n
            if (chunkRemaining == 0L) {
                // Trailing CRLF after chunk data.
                val cr = input.read()
                val lf = input.read()
                if (cr != '\r'.code || lf != '\n'.code) {
                    throw IOException("Bad chunk terminator")
                }
            }
            return n
        }
    }

    // ---- check ----------------------------------------------------------

    /** Newer release, or null if up to date. Throws on failure. */
    fun check(context: Context, currentVersion: String): UpdateInfo? {
        val resp = httpGet(
            context, URL(LATEST), accept = "application/vnd.github+json",
        )
        try {
            if (resp.status != 200) error("HTTP ${resp.status}")
            val json = JSONObject(resp.body.bufferedReader().readText())
            val tag = json.optString("tag_name").removePrefix("v")
            if (tag.isEmpty() || !isNewer(tag, currentVersion)) return null
            var apkUrl = ""
            var sha256Url = ""
            json.optJSONArray("assets")?.let { assets ->
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name")
                    val url = a.optString("browser_download_url")
                    if (!isAllowedUrl(url)) continue
                    when {
                        name.endsWith(".apk") && apkUrl.isEmpty() -> apkUrl = url
                        name.endsWith(".apk.sha256") && sha256Url.isEmpty() ->
                            sha256Url = url
                    }
                }
            }
            val pageUrl = json.optString("html_url")
                .takeIf { isAllowedUrl(it) } ?: ""
            return UpdateInfo(tag, apkUrl, pageUrl, sha256Url)
        } finally {
            resp.close()
        }
    }

    /**
     * Semver-ish compare including prerelease suffixes: 1.9.1 > 1.9.1-pre,
     * 1.9.1-pre.2 > 1.9.1-pre.1, numeric identifiers compare numerically
     * and rank below alphanumeric ones.
     */
    private fun isNewer(remote: String, current: String): Boolean =
        compareVersions(remote, current) > 0

    private fun compareVersions(a: String, b: String): Int {
        fun core(v: String) = v.substringBefore('-').substringBefore('+')
            .split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val ca = core(a); val cb = core(b)
        for (i in 0 until maxOf(ca.size, cb.size)) {
            val d = ca.getOrElse(i) { 0 }.compareTo(cb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        val pa = a.substringAfter('-', "").substringBefore('+')
        val pb = b.substringAfter('-', "").substringBefore('+')
        if (pa.isEmpty() && pb.isEmpty()) return 0
        if (pa.isEmpty()) return 1 // release > prerelease
        if (pb.isEmpty()) return -1
        val ia = pa.split('.'); val ib = pb.split('.')
        for (i in 0 until maxOf(ia.size, ib.size)) {
            if (i >= ia.size) return -1 // fewer identifiers ranks lower
            if (i >= ib.size) return 1
            val xa = ia[i]; val xb = ib[i]
            val na = xa.toLongOrNull(); val nb = xb.toLongOrNull()
            val d = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1
                nb != null -> 1
                else -> xa.compareTo(xb)
            }
            if (d != 0) return d
        }
        return 0
    }

    // ---- download -------------------------------------------------------

    /**
     * Downloads the APK inside the app (through the tunnel SOCKS proxy when
     * connected, direct otherwise) into app-private storage, then verifies
     * the published SHA-256 and the release signing certificate before the
     * download is reported complete. Returns a download id for
     * [downloadProgress] / [installDownloaded] / [cancelDownload].
     */
    fun enqueueDownload(context: Context, info: UpdateInfo): Long {
        val id = nextId.incrementAndGet()
        val dir = File(context.filesDir, "updates").apply { mkdirs() }
        val file = File(dir, "NexTunnel-${info.version}.apk")
        val state = DownloadState(info, file)
        downloads[id] = state
        val appContext = context.applicationContext
        Thread({ runDownload(appContext, state) }, "nex-update-download").start()
        return id
    }

    private fun runDownload(context: Context, state: DownloadState) {
        val part = File(state.file.parentFile, state.file.name + ".part")
        try {
            require(isAllowedUrl(state.info.apkUrl)) { "APK URL host not allowed" }
            require(isAllowedUrl(state.info.sha256Url)) {
                "No SHA-256 asset for this release"
            }
            val expectedHash = fetchExpectedHash(context, state.info.sha256Url)

            val resp = httpGet(context, URL(state.info.apkUrl))
            try {
                if (resp.status != 200) error("HTTP ${resp.status}")
                val total = resp.contentLength
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                resp.body.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (state.cancelled) error("cancelled")
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            done += n
                            state.progress =
                                if (total > 0) (done * 100 / total).toInt()
                                    .coerceIn(0, 99)
                                else -2
                        }
                    }
                }
                val actualHash = digest.digest().toHex()
                if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                    error("SHA-256 mismatch")
                }
            } finally {
                resp.close()
            }

            if (!verifyApkCertificate(context, part)) {
                error("Signing certificate mismatch")
            }
            if (state.file.exists()) state.file.delete()
            if (!part.renameTo(state.file)) error("Could not store update APK")
            state.verified = true
            state.progress = 100
        } catch (e: Exception) {
            part.delete()
            if (!state.verified) state.file.delete()
            state.error = e.message
            state.progress = -1
            TunnelState.log("ERROR", "Update download failed: ${e.message}")
        }
    }

    private fun fetchExpectedHash(context: Context, url: String): String {
        val resp = httpGet(context, URL(url))
        try {
            if (resp.status != 200) error("SHA-256 fetch HTTP ${resp.status}")
            val text = resp.body.bufferedReader().readText()
            return Regex("[0-9a-fA-F]{64}").find(text)?.value
                ?: error("SHA-256 asset malformed")
        } finally {
            resp.close()
        }
    }

    /** Archive must be this app, signed with the release certificate. */
    private fun verifyApkCertificate(context: Context, apk: File): Boolean {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageArchiveInfo(
                apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES,
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNATURES)
        } ?: return false
        if (info.packageName != context.packageName) return false
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return false
        return certs.any { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .toHex() == RELEASE_CERT_SHA256
        }
    }

    /** Progress 0..100 (100 = downloaded AND verified), -1 failed/cancelled,
     *  -2 still running with unknown size. */
    fun downloadProgress(context: Context, id: Long): Int =
        downloads[id]?.progress ?: -1

    /** Error message for a failed download, if any. */
    fun downloadError(id: Long): String? = downloads[id]?.error

    fun cancelDownload(id: Long) {
        downloads[id]?.let {
            it.cancelled = true
            it.progress = -1
        }
    }

    /**
     * Hands the verified APK to PackageInstaller from app-private storage
     * (no FileProvider / public Downloads needed). The system confirmation
     * and result arrive in UpdateDownloadReceiver.
     */
    fun installDownloaded(context: Context, id: Long): Boolean {
        val state = downloads[id] ?: return false
        if (!state.verified || !state.file.exists()) return false
        return runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            ).apply { setAppPackageName(context.packageName) }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                state.file.inputStream().use { input ->
                    session.openWrite("update.apk", 0, state.file.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val statusIntent = Intent(
                    context,
                    app.nextunnel.service.UpdateDownloadReceiver::class.java,
                ).setAction(ACTION_INSTALL_STATUS)
                val pending = android.app.PendingIntent.getBroadcast(
                    context, sessionId, statusIntent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
            }
            true
        }.getOrElse {
            TunnelState.log("ERROR", "Update install failed: ${it.message}")
            false
        }
    }

    fun openPage(context: Context, url: String) {
        if (!isAllowedUrl(url)) return
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    // ---- http helpers ---------------------------------------------------

    private fun isAllowedUrl(url: String): Boolean = runCatching {
        val u = URL(url)
        u.protocol == "https" && u.host in ALLOWED_HOSTS
    }.getOrDefault(false)

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    const val ACTION_INSTALL_STATUS = "app.nextunnel.action.UPDATE_INSTALL_STATUS"
}
