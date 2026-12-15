package app.nextunnel.engine

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val apkUrl: String, val pageUrl: String)

object UpdateManager {
    private const val LATEST =
        "https://api.github.com/repos/RHineIx/NexTunnel/releases/latest"

    /**
     * Newer stable release, or null if up to date. Throws on failure.
     * When the tunnel is up, route through its local SOCKS proxy: the app
     * itself is excluded from the VPN, so a direct request would leave on
     * the carrier network (which blocks GitHub for this user).
     */
    fun check(context: Context, currentVersion: String): UpdateInfo? {
        val proxy = if (TunnelState.connected.value) {
            val port = app.nextunnel.data.Settings.getInt(context, "localPort", 10808)
            java.net.Proxy(
                java.net.Proxy.Type.SOCKS,
                java.net.InetSocketAddress("127.0.0.1", port),
            )
        } else java.net.Proxy.NO_PROXY
        // Connected: tunnel only, never fall back to a direct carrier
        // request. Disconnected: direct is the only path.
        return checkVia(proxy, currentVersion)
    }

    private fun checkVia(proxy: java.net.Proxy, currentVersion: String): UpdateInfo? {
        val conn = URL(LATEST).openConnection(proxy) as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "NexTunnel")
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name").removePrefix("v")
            if (tag.isEmpty() || !isNewer(tag, currentVersion)) return null
            var apkUrl = ""
            json.optJSONArray("assets")?.let { assets ->
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        val url = a.optString("browser_download_url")
                        if (url.startsWith("https://github.com/")) apkUrl = url
                        break
                    }
                }
            }
            return UpdateInfo(tag, apkUrl, json.optString("html_url"))
        } finally {
            conn.disconnect()
        }
    }

    private fun isNewer(remote: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.')
            .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val r = parts(remote); val c = parts(current)
        for (i in 0 until maxOf(r.size, c.size)) {
            val rv = r.getOrElse(i) { 0 }; val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    /** Enqueues the APK in the phone's Download Manager. Returns download id. */
    fun enqueueDownload(context: Context, info: UpdateInfo): Long {
        val request = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("NexTunnel v${info.version}")
            .setDescription("Downloading update…")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
            )
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS, "NexTunnel-${info.version}.apk",
            )
        val dm = context.getSystemService(DownloadManager::class.java)
        return dm.enqueue(request)
    }

    /** Progress 0..100, or -1 failed, -2 still running with unknown size. */
    fun downloadProgress(context: Context, id: Long): Int {
        val dm = context.getSystemService(DownloadManager::class.java)
        dm.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) return -1
            return when (cursor.getInt(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS),
            )) {
                DownloadManager.STATUS_SUCCESSFUL -> 100
                DownloadManager.STATUS_FAILED -> -1
                else -> {
                    val total = cursor.getLong(
                        cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                    )
                    val done = cursor.getLong(
                        cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR,
                        ),
                    )
                    if (total > 0) (done * 100 / total).toInt() else -2
                }
            }
        }
        return -1
    }

    /** Opens the installer for a finished Download Manager download. */
    fun installDownloaded(context: Context, id: Long): Boolean {
        val dm = context.getSystemService(DownloadManager::class.java)
        val uri = dm.getUriForDownloadedFile(id) ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun openPage(context: Context, url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
