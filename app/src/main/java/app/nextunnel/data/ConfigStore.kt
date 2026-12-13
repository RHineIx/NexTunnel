package app.nextunnel.data

import android.content.Context
import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.TunnelConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object ConfigStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "configs.json")

    fun load(ctx: Context): List<TunnelConfig> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            // Purge the old built-in demo configs (ids 1-4 on example.net).
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
                .filterNot { it.id in 1L..4L && it.server.endsWith("example.net") }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(ctx: Context, configs: List<TunnelConfig>) {
        val arr = JSONArray()
        configs.forEach { arr.put(toJson(it)) }
        file(ctx).writeText(arr.toString())
    }

    fun toJson(c: TunnelConfig): JSONObject = JSONObject().apply {
        put("id", c.id); put("name", c.name); put("server", c.server); put("port", c.port)
        put("protocol", c.protocol.name); put("security", c.security.name)
        put("detail", c.detail); put("pingMs", c.pingMs)
        put("uuid", c.uuid); put("password", c.password); put("username", c.username)
        put("privateKey", c.privateKey); put("network", c.network); put("sni", c.sni)
        put("host", c.host); put("path", c.path); put("serviceName", c.serviceName)
        put("flow", c.flow); put("fingerprint", c.fingerprint); put("publicKey", c.publicKey)
        put("shortId", c.shortId); put("spiderX", c.spiderX); put("alterId", c.alterId)
        put("method", c.method); put("encryption", c.encryption)
        put("injectMode", c.injectMode); put("payload", c.payload)
        put("proxyHost", c.proxyHost); put("proxyPort", c.proxyPort)
        put("dnsttDomain", c.dnsttDomain); put("dnsttPubKey", c.dnsttPubKey)
        put("dnsServer", c.dnsServer); put("rawJson", c.rawJson)
        put("locked", c.locked); put("expiresAt", c.expiresAt)
        put("allowInsecure", c.allowInsecure); put("alpn", c.alpn); put("headerType", c.headerType)
        put("muxEnabled", c.muxEnabled); put("bufferSize", c.bufferSize); put("injectPort", c.injectPort)
    }

    fun fromJson(o: JSONObject): TunnelConfig = TunnelConfig(
        id = o.optLong("id", System.currentTimeMillis()),
        name = o.optString("name", "Untitled"),
        server = o.optString("server"),
        port = o.optInt("port", 443),
        protocol = runCatching { Protocol.valueOf(o.optString("protocol", "VLESS")) }.getOrDefault(Protocol.VLESS),
        security = runCatching { Security.valueOf(o.optString("security", "NONE")) }.getOrDefault(Security.NONE),
        detail = o.optString("detail"),
        pingMs = o.optInt("pingMs"),
        uuid = o.optString("uuid"), password = o.optString("password"),
        username = o.optString("username"), privateKey = o.optString("privateKey"),
        network = o.optString("network", "tcp"), sni = o.optString("sni"),
        host = o.optString("host"), path = o.optString("path"),
        serviceName = o.optString("serviceName"), flow = o.optString("flow"),
        fingerprint = o.optString("fingerprint", "chrome"),
        publicKey = o.optString("publicKey"), shortId = o.optString("shortId"),
        spiderX = o.optString("spiderX"), alterId = o.optInt("alterId"),
        method = o.optString("method", "aes-256-gcm"),
        encryption = o.optString("encryption", "none"),
        injectMode = o.optString("injectMode", "direct"), payload = o.optString("payload"),
        proxyHost = o.optString("proxyHost"), proxyPort = o.optInt("proxyPort"),
        dnsttDomain = o.optString("dnsttDomain"), dnsttPubKey = o.optString("dnsttPubKey"),
        dnsServer = o.optString("dnsServer", "8.8.8.8:53"), rawJson = o.optString("rawJson"),
        locked = o.optBoolean("locked", false), expiresAt = o.optLong("expiresAt", 0L),
        allowInsecure = o.optBoolean("allowInsecure"), alpn = o.optString("alpn", "h2,http/1.1"),
        headerType = o.optString("headerType", "none"), muxEnabled = o.optBoolean("muxEnabled"),
        bufferSize = o.optInt("bufferSize", 32768), injectPort = o.optInt("injectPort"),
    )
}

object Settings {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun getBool(ctx: Context, key: String, def: Boolean) = prefs(ctx).getBoolean(key, def)
    fun putBool(ctx: Context, key: String, v: Boolean) = prefs(ctx).edit().putBoolean(key, v).apply()
    fun getInt(ctx: Context, key: String, def: Int) = prefs(ctx).getInt(key, def)
    fun putInt(ctx: Context, key: String, v: Int) = prefs(ctx).edit().putInt(key, v).apply()
    fun getString(ctx: Context, key: String, def: String) = prefs(ctx).getString(key, def) ?: def
    fun putString(ctx: Context, key: String, v: String) = prefs(ctx).edit().putString(key, v).apply()
    fun getLong(ctx: Context, key: String, def: Long) = prefs(ctx).getLong(key, def)
    fun putLong(ctx: Context, key: String, v: Long) = prefs(ctx).edit().putLong(key, v).apply()
    fun getFloat(ctx: Context, key: String, def: Float) = prefs(ctx).getFloat(key, def)
    fun putFloat(ctx: Context, key: String, v: Float) = prefs(ctx).edit().putFloat(key, v).apply()
    fun getStringSet(ctx: Context, key: String): Set<String> =
        prefs(ctx).getStringSet(key, emptySet()) ?: emptySet()
    fun putStringSet(ctx: Context, key: String, v: Set<String>) =
        prefs(ctx).edit().putStringSet(key, v).apply()
}
