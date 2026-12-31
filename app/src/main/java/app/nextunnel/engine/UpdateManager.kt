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
 * Session credentials for the local SOCKS inbound. The default provider
 * reads EngineManager's per-session credentials; null means no session.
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

    private const val MAX_APK_BYTES = 200L * 1024 * 1024
    private const val MAX_JSON_BYTES = 2L * 1024 * 1024
    private const val MAX_SHA_BYTES = 4096L
    private const val MAX_HEADER_COUNT = 100
    private const val MAX_HEADER_BYTES = 64 * 1024
    private const val CHECK_DEADLINE_MS = 60_000L
    private const val DOWNLOAD_DEADLINE_MS = 10 * 60_000L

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
        @Volatile var expectedHash: String = ""
        @Volatile var activeResponse: HttpResponse? = null
        val createdAt: Long = System.currentTimeMillis()
        @Volatile var finishedAt: Long = 0L
        val terminal: Boolean get() = progress == 100 || progress == -1
    }

    private val downloads = ConcurrentHashMap<Long, DownloadState>()
    private val nextId = AtomicLong(System.currentTimeMillis())
    private val downloadLock = Any()
    @Volatile private var activeDownloadId: Long = -1L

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
        deadlineMs: Long = CHECK_DEADLINE_MS,
    ): HttpResponse {
        val deadline = System.nanoTime() + deadlineMs * 1_000_000L
        var url = start
        repeat(6) {
            require(System.nanoTime() < deadline) { "Request deadline exceeded" }
            require(isAllowedUrl(url.toString())) {
                "URL host not allowed: ${url.host}"
            }
            val resp = httpGetOnce(context, url, accept, deadline)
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
        deadlineNanos: Long,
    ): HttpResponse {
        val host = url.host
        val port = 443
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
            val remainingMs = ((deadlineNanos - System.nanoTime()) / 1_000_000L)
                .coerceIn(1L, 30_000L)
            raw.soTimeout = remainingMs.toInt()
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
            var headerBytes = statusLine.length
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                headerBytes += line.length + 2
                if (headers.size >= MAX_HEADER_COUNT || headerBytes > MAX_HEADER_BYTES) {
                    error("HTTP headers too large")
                }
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
            if (size < 0 || size > MAX_APK_BYTES) throw IOException("Chunk too large")
            if (size == 0L) {
                // Trailer headers until empty line, bounded like headers.
                var trailerBytes = 0
                var trailerCount = 0
                while (true) {
                    val trailer = readChunkLine() ?: break
                    if (trailer.isEmpty()) break
                    trailerBytes += trailer.length + 2
                    if (++trailerCount > MAX_HEADER_COUNT ||
                        trailerBytes > MAX_HEADER_BYTES
                    ) throw IOException("HTTP trailers too large")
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

    private fun readTextLimited(input: InputStream, maxBytes: Long): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= maxBytes) { "Response too large" }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** Newer release, or null if up to date. Throws on failure. */
    fun check(context: Context, currentVersion: String): UpdateInfo? {
        val resp = httpGet(
            context, URL(LATEST), accept = "application/vnd.github+json",
        )
        try {
            if (resp.status != 200) error("HTTP ${resp.status}")
            if (resp.contentLength > MAX_JSON_BYTES) error("Release metadata too large")
            val json = JSONObject(readTextLimited(resp.body, MAX_JSON_BYTES))
            val tag = json.optString("tag_name").removePrefix("v")
            if (!tag.matches(Regex("[0-9]+(\\.[0-9]+){1,3}([-+][0-9A-Za-z.-]+)?"))) {
                return null
            }
            if (!isNewer(tag, currentVersion)) return null
            // Pair the APK with its own .sha256 by exact name; prefer an
            // arm64 asset. Never mix first-apk with first-sha.
            val apks = mutableMapOf<String, String>()
            val shas = mutableMapOf<String, String>()
            json.optJSONArray("assets")?.let { assets ->
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name")
                    val url = a.optString("browser_download_url")
                    val size = a.optLong("size", 0L)
                    if (!isAllowedUrl(url)) continue
                    when {
                        name.endsWith(".apk.sha256") -> shas[name.removeSuffix(".sha256")] = url
                        name.endsWith(".apk") && size in 0..MAX_APK_BYTES -> apks[name] = url
                    }
                }
            }
            val paired = apks.keys.filter { it in shas }
                .sortedWith(compareByDescending<String> { "arm64" in it.lowercase() }
                    .thenBy { it })
                .firstOrNull()
            val pageUrl = json.optString("html_url")
                .takeIf { isAllowedUrl(it) } ?: ""
            return UpdateInfo(
                tag,
                paired?.let { apks[it] } ?: "",
                pageUrl,
                paired?.let { shas[it] } ?: "",
            )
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
        synchronized(downloadLock) {
            // Single-flight: a second request joins the running download
            // instead of racing it on the same .part file.
            val active = downloads[activeDownloadId]
            if (active != null && !active.terminal && !active.cancelled) {
                return activeDownloadId
            }
            pruneDownloadsLocked()
            val id = nextId.incrementAndGet()
            val dir = File(context.filesDir, "updates").apply { mkdirs() }
            val safeVersion = info.version
                .replace(Regex("[^0-9A-Za-z._-]"), "_")
                .trim('.', '_').take(64).ifBlank { "unknown" }
            val file = File(dir, "NexTunnel-$safeVersion.apk")
            require(file.canonicalFile.parentFile == dir.canonicalFile) {
                "Invalid update file name"
            }
            val state = DownloadState(info, file)
            downloads[id] = state
            activeDownloadId = id
            val appContext = context.applicationContext
            Thread({ runDownload(appContext, id, state) }, "nex-update-download").start()
            return id
        }
    }

    private fun pruneDownloadsLocked() {
        val terminal = downloads.entries
            .filter { it.value.terminal }
            .sortedByDescending { it.value.finishedAt }
        terminal.drop(4).forEach { downloads.remove(it.key) }
    }

    private fun runDownload(context: Context, id: Long, state: DownloadState) {
        val part = File(state.file.parentFile, state.file.name + ".part")
        val deadline = System.nanoTime() + DOWNLOAD_DEADLINE_MS * 1_000_000L
        try {
            require(isAllowedUrl(state.info.apkUrl)) { "APK URL host not allowed" }
            require(isAllowedUrl(state.info.sha256Url)) {
                "No paired SHA-256 asset for this release"
            }
            val expectedHash = fetchExpectedHash(context, state)
            state.expectedHash = expectedHash

            val resp = httpGet(
                context, URL(state.info.apkUrl), deadlineMs = DOWNLOAD_DEADLINE_MS,
            )
            state.activeResponse = resp
            try {
                if (resp.status != 200) error("HTTP ${resp.status}")
                val total = resp.contentLength
                if (total > MAX_APK_BYTES) error("Update APK too large")
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                resp.body.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (state.cancelled) error("cancelled")
                            if (System.nanoTime() > deadline) {
                                error("Download deadline exceeded")
                            }
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            if (done > MAX_APK_BYTES) error("Update APK too large")
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            state.progress =
                                if (total > 0) (done * 100 / total).toInt()
                                    .coerceIn(0, 99)
                                else -2
                        }
                    }
                }
                if (total > 0 && done != total) error("Download truncated")
                val actualHash = digest.digest().toHex()
                if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                    error("SHA-256 mismatch")
                }
            } finally {
                state.activeResponse = null
                resp.close()
            }

            if (!verifyApk(context, part, state.info)) {
                error("APK verification failed")
            }
            if (!part.renameTo(state.file)) {
                part.copyTo(state.file, overwrite = true)
                part.delete()
            }
            state.verified = true
            state.progress = 100
        } catch (e: Exception) {
            part.delete()
            if (!state.verified) state.file.delete()
            state.error = e.message
            state.progress = -1
            TunnelState.log("ERROR", "Update download failed: ${e.message}")
        } finally {
            state.activeResponse = null
            state.finishedAt = System.currentTimeMillis()
            synchronized(downloadLock) {
                if (activeDownloadId == id) activeDownloadId = -1L
                pruneDownloadsLocked()
            }
        }
    }

    private fun fetchExpectedHash(context: Context, state: DownloadState): String {
        val resp = httpGet(context, URL(state.info.sha256Url))
        state.activeResponse = resp
        try {
            if (resp.status != 200) error("SHA-256 fetch HTTP ${resp.status}")
            if (resp.contentLength > MAX_SHA_BYTES) error("SHA-256 asset too large")
            val text = readTextLimited(resp.body, MAX_SHA_BYTES)
            return Regex("[0-9a-fA-F]{64}").find(text)?.value
                ?: error("SHA-256 asset malformed")
        } finally {
            state.activeResponse = null
            resp.close()
        }
    }

    /** Archive must be this app, newer than installed, arm64-only, and
     *  signed by exactly the release certificate. */
    private fun verifyApk(context: Context, apk: File, info: UpdateInfo): Boolean {
        if (!apk.exists() || apk.length() !in 1..MAX_APK_BYTES) return false
        val pm = context.packageManager
        val archive = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageArchiveInfo(
                apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES,
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNATURES)
        } ?: return false
        if (archive.packageName != context.packageName) return false
        val archiveVersion = archive.versionName?.removePrefix("v") ?: return false
        if (archiveVersion != info.version) return false
        val archiveCode = if (Build.VERSION.SDK_INT >= 28) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION") archive.versionCode.toLong()
        }
        val installed = runCatching {
            val current = pm.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) current.longVersionCode
            else @Suppress("DEPRECATION") current.versionCode.toLong()
        }.getOrDefault(0L)
        if (archiveCode <= installed) return false
        // Release workflow versionCode formula; reject a mismatch when
        // the version is in the formula's valid range.
        val parts = info.version.substringBefore('-').split('.')
            .map { it.toIntOrNull() }
        if (parts.size == 3 && parts.all { it != null } &&
            parts[1]!! < 100 && parts[2]!! < 100
        ) {
            val expected = parts[0]!! * 10_000L + parts[1]!! * 100L + parts[2]!!
            if (archiveCode != expected) return false
        }
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            archive.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            archive.signatures
        } ?: return false
        if (certs.size != 1) return false
        val certOk = MessageDigest.getInstance("SHA-256")
            .digest(certs[0].toByteArray()).toHex() == RELEASE_CERT_SHA256
        if (!certOk) return false
        // arm64-only app: require arm64 native libs, reject other ABIs.
        return runCatching {
            java.util.zip.ZipFile(apk).use { zip ->
                val abis = zip.entries().asSequence()
                    .map { it.name }
                    .filter { it.startsWith("lib/") && it.endsWith(".so") }
                    .map { it.removePrefix("lib/").substringBefore('/') }
                    .toSet()
                abis == setOf("arm64-v8a")
            }
        }.getOrDefault(false)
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
            // Closing the socket interrupts a blocked read immediately,
            // instead of waiting for the read timeout.
            runCatching { it.activeResponse?.close() }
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
        // Hash + copy run off the caller's thread (UI): ~29MB must not
        // freeze the screen. Failure lands in state.error/progress.
        Thread { installDownloadedSync(context.applicationContext, id) }
            .apply { isDaemon = true; name = "nex-update-install" }.start()
        return true
    }

    private fun installDownloadedSync(context: Context, id: Long): Boolean {
        val state = downloads[id] ?: return false
        if (!state.verified || !state.file.exists()) return false
        // Re-verify at install time: the file may have been replaced
        // between download verification and now.
        val hashOk = state.expectedHash.isNotEmpty() && runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            state.file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().toHex().equals(state.expectedHash, ignoreCase = true)
        }.getOrDefault(false)
        if (!hashOk || !verifyApk(context, state.file, state.info)) {
            state.verified = false
            state.progress = -1
            state.error = "Update file failed re-verification"
            return false
        }
        var sessionId = -1
        return runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            ).apply { setAppPackageName(context.packageName) }
            sessionId = installer.createSession(params)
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
            if (sessionId >= 0) {
                runCatching {
                    context.packageManager.packageInstaller.abandonSession(sessionId)
                }
            }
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
        u.protocol == "https" && u.host in ALLOWED_HOSTS &&
            (u.port == -1 || u.port == 443) && u.userInfo == null
    }.getOrDefault(false)

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    const val ACTION_INSTALL_STATUS = "app.nextunnel.action.UPDATE_INSTALL_STATUS"
}
