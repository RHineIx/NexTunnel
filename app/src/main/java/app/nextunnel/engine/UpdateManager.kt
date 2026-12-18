package app.nextunnel.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.Authenticator
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.URL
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

    private val ALLOWED_HOSTS = setOf("github.com", "objects.githubusercontent.com")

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

    // ---- proxy ----------------------------------------------------------

    /**
     * When the tunnel is up, route through its local SOCKS proxy: the app
     * itself is excluded from the VPN, so a direct request would leave on
     * the carrier network (which blocks GitHub for this user). Never fall
     * back to direct while connected.
     */
    private fun proxyFor(context: Context): Proxy {
        if (!TunnelState.connected.value) return Proxy.NO_PROXY
        val port = app.nextunnel.data.Settings.getInt(context, "localPort", 10808)
        installSocksAuthenticator(port)
        return Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
    }

    @Volatile
    private var authenticatorPort: Int = -1

    private fun installSocksAuthenticator(port: Int) {
        if (authenticatorPort == port) return
        authenticatorPort = port
        // SOCKS5 username/password auth in java.net goes through the
        // default Authenticator; answer only for our loopback proxy.
        Authenticator.setDefault(object : Authenticator() {
            override fun getPasswordAuthentication(): PasswordAuthentication? {
                if (requestorType != RequestorType.PROXY) return null
                if (requestingHost != "127.0.0.1" || requestingPort != authenticatorPort) {
                    return null
                }
                val creds = socksCredentialsProvider?.credentials() ?: return null
                return PasswordAuthentication(creds.first, creds.second.toCharArray())
            }
        })
    }

    // ---- check ----------------------------------------------------------

    /** Newer release, or null if up to date. Throws on failure. */
    fun check(context: Context, currentVersion: String): UpdateInfo? =
        checkVia(proxyFor(context), currentVersion)

    private fun checkVia(proxy: Proxy, currentVersion: String): UpdateInfo? {
        val conn = openGet(URL(LATEST), proxy)
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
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
            conn.disconnect()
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
            val proxy = proxyFor(context)
            val expectedHash = fetchExpectedHash(state.info.sha256Url, proxy)

            val conn = openGetFollowingRedirects(URL(state.info.apkUrl), proxy)
            try {
                if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                conn.inputStream.use { input ->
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
                conn.disconnect()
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

    private fun fetchExpectedHash(url: String, proxy: Proxy): String {
        val conn = openGetFollowingRedirects(URL(url), proxy)
        try {
            if (conn.responseCode != 200) error("SHA-256 fetch HTTP ${conn.responseCode}")
            val text = conn.inputStream.bufferedReader().readText()
            return Regex("[0-9a-fA-F]{64}").find(text)?.value
                ?: error("SHA-256 asset malformed")
        } finally {
            conn.disconnect()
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

    private fun openGet(url: URL, proxy: Proxy): HttpURLConnection =
        (url.openConnection(proxy) as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "NexTunnel")
            connectTimeout = 10_000
            readTimeout = 30_000
            instanceFollowRedirects = false
        }

    /** Manual redirects so every hop's host is validated. */
    private fun openGetFollowingRedirects(start: URL, proxy: Proxy): HttpURLConnection {
        var url = start
        repeat(5) {
            require(isAllowedUrl(url.toString())) { "URL host not allowed: ${url.host}" }
            val conn = openGet(url, proxy)
            val code = conn.responseCode
            if (code in 301..308 && code != 304) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrEmpty()) error("Redirect without Location")
                url = URL(url, location)
            } else {
                return conn
            }
        }
        error("Too many redirects")
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    const val ACTION_INSTALL_STATUS = "app.nextunnel.action.UPDATE_INSTALL_STATUS"
}
