package app.nextunnel.data

import android.content.Context
import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.TunnelConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object ConfigStore {
    /** True after a load hit an unreadable store; UI warns once. */
    val storeRecovered = kotlinx.coroutines.flow.MutableStateFlow(false)

    private fun file(ctx: Context) = File(ctx.filesDir, "configs.enc")
    private fun legacyFile(ctx: Context) = File(ctx.filesDir, "configs.json")

    // AES-256-GCM with a non-exportable Android Keystore key, so configs
    // (server, UUID, passwords, keys) are never plaintext at rest.
    private fun key(): javax.crypto.SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry("nextunnel-configs", null) as? java.security.KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }
        val gen = javax.crypto.KeyGenerator.getInstance(
            android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        )
        gen.init(
            android.security.keystore.KeyGenParameterSpec.Builder(
                "nextunnel-configs",
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                    android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): ByteArray {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    }

    private fun decrypt(data: ByteArray): String {
        require(data.size > 12) { "config store too short" }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE, key(),
            javax.crypto.spec.GCMParameterSpec(128, data.copyOfRange(0, 12)),
        )
        return String(cipher.doFinal(data.copyOfRange(12, data.size)), Charsets.UTF_8)
    }

    private fun parse(text: String): List<TunnelConfig> {
        val arr = JSONArray(text)
        // Purge the old built-in demo configs (ids 1-4 on example.net).
        return (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
            .filterNot { it.id in 1L..4L && it.server.endsWith("example.net") }
    }

    @Synchronized
    fun load(ctx: Context): List<TunnelConfig> {
        val f = file(ctx)
        val legacy = legacyFile(ctx)
        if (f.exists()) {
            try {
                return parse(decrypt(f.readBytes()))
            } catch (e: Exception) {
                // Never let a later save overwrite an unreadable store:
                // keep the blob aside (still encrypted) for recovery, then
                // fall back to any plaintext legacy file below.
                storeRecovered.value = true
                val broken = File(
                    ctx.filesDir, "configs.enc.broken-" + System.currentTimeMillis(),
                )
                if (!runCatching { f.renameTo(broken) }.getOrDefault(false)) {
                    // Never delete the only copy: remove the original
                    // only after the timestamped copy is safely written.
                    runCatching { f.copyTo(broken); f.delete() }
                }
            }
        }
        if (!legacy.exists()) return emptyList()
        return try {
            val configs = parse(legacy.readText())
            // Migrate plaintext configs.json to encrypted storage. save()
            // verifies the encrypted copy before deleting the legacy file.
            save(ctx, configs)
            configs
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun save(ctx: Context, configs: List<TunnelConfig>) {
        val arr = JSONArray()
        configs.forEach { arr.put(toJson(it)) }
        val plain = arr.toString()
        val target = file(ctx)
        // Atomic replace: write a temp file, verify it decrypts back to the
        // same text, then rename over the store. A crash mid-write can
        // never truncate the only copy of the configs.
        val tmp = File(ctx.filesDir, "configs.enc.tmp")
        tmp.writeBytes(encrypt(plain))
        check(decrypt(tmp.readBytes()) == plain) { "config store verify failed" }
        if (!tmp.renameTo(target)) {
            target.delete()
            check(tmp.renameTo(target)) { "config store rename failed" }
        }
        // Plaintext legacy is removed only after the encrypted copy is in
        // place and verified.
        legacyFile(ctx).delete()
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
        put("dnsServer", c.dnsServer)
        put("locked", c.locked); put("expiresAt", c.expiresAt)
        put("allowInsecure", c.allowInsecure); put("alpn", c.alpn); put("headerType", c.headerType)
        put("muxEnabled", c.muxEnabled); put("bufferSize", c.bufferSize); put("injectPort", c.injectPort)
    }

    private fun parseSecurity(raw: String, strict: Boolean): Security =
        runCatching { Security.valueOf(raw) }.getOrElse {
            if (strict) throw IllegalArgumentException("Unknown security: $raw")
            android.util.Log.w("NexTunnel", "Unknown stored security '$raw', treating as NONE")
            Security.NONE
        }

    /**
     * [strictSecurity] for import paths: an unknown security value is
     * rejected (throws) instead of silently downgrading to NONE. Own-store
     * loads stay lenient so one bad value cannot brick saved configs, but
     * the downgrade is logged.
     */
    fun fromJson(o: JSONObject, strictSecurity: Boolean = false): TunnelConfig = TunnelConfig(
        id = o.optLong("id", System.currentTimeMillis()),
        name = o.optString("name", "Untitled"),
        server = o.optString("server"),
        port = o.optInt("port", 443),
        protocol = runCatching { Protocol.valueOf(o.optString("protocol", "VLESS")) }.getOrDefault(Protocol.VLESS),
        security = parseSecurity(o.optString("security", "NONE"), strictSecurity),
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
        dnsServer = o.optString("dnsServer", "8.8.8.8:53"),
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
