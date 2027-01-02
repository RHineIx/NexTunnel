package app.nextunnel.data

import android.content.Context
import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.ConfigValidation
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

    // v2 files (magic + IV + ciphertext, AAD-bound) are read for
    // compatibility with builds that wrote them, but writes stay in the
    // legacy format (bare IV + ciphertext): a v2 store is unreadable by
    // older builds, so writing it would make downgrading lose every
    // config from the UI. Legacy writes keep rollback safe both ways.
    private val formatMagic = "NEXCFG2\n".toByteArray(Charsets.US_ASCII)
    private val formatAad = "nextunnel-configs-v2".toByteArray(Charsets.US_ASCII)

    private fun encrypt(plain: String): ByteArray {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    }

    private fun decrypt(data: ByteArray): String {
        val v2 = data.size > formatMagic.size &&
            formatMagic.indices.all { data[it] == formatMagic[it] }
        val offset = if (v2) formatMagic.size else 0
        require(data.size > offset + 12) { "config store too short" }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE, key(),
            javax.crypto.spec.GCMParameterSpec(128, data.copyOfRange(offset, offset + 12)),
        )
        if (v2) cipher.updateAAD(formatAad)
        return String(cipher.doFinal(data.copyOfRange(offset + 12, data.size)), Charsets.UTF_8)
    }

    private data class ParseResult(
        val configs: List<TunnelConfig>, val failed: Int,
        val failedRaw: List<String> = emptyList(),
    )

    // Raw JSON of stored elements the strict validator rejected. They are
    // merged back verbatim on every save so a later save can never delete
    // a config merely because this build cannot parse it. Format unchanged.
    @Volatile private var unreadableRaw: List<String> = emptyList()

    private val idSeq = java.util.concurrent.atomic.AtomicLong(0)
    fun newId(): Long {
        val now = System.currentTimeMillis()
        while (true) {
            val prev = idSeq.get()
            val next = maxOf(now, prev + 1)
            if (idSeq.compareAndSet(prev, next)) return next
        }
    }

    /** One corrupt element must not nuke the whole store: valid configs
     *  survive, failures are counted so the caller can warn. */
    private fun parse(text: String): ParseResult {
        val arr = JSONArray(text)
        var failed = 0
        val failedRaw = mutableListOf<String>()
        val seen = mutableSetOf<Long>()
        val configs = mutableListOf<TunnelConfig>()
        for (i in 0 until arr.length()) {
            val cfg = runCatching { fromJson(arr.getJSONObject(i)) }.getOrElse {
                failed++
                failedRaw += arr.getJSONObject(i).toString()
                android.util.Log.w("NexTunnel", "Skipping corrupt stored config: ${it.message}")
                null
            } ?: continue
            if (cfg.id in 1L..4L && cfg.server.endsWith("example.net")) continue
            // Duplicate ids would make delete/edit hit the wrong config.
            configs += if (seen.add(cfg.id)) cfg else cfg.copy(id = newId())
        }
        return ParseResult(configs, failed, failedRaw)
    }

    private fun pruneBroken(ctx: Context) {
        ctx.filesDir.listFiles { f -> f.name.startsWith("configs.enc.broken-") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { runCatching { it.delete() } }
    }

    // Set when the plaintext legacy file could not be fully migrated;
    // while set, save() must not delete it (it may hold the only copy
    // of configs that failed to parse).
    @Volatile private var legacyMigrationFailed = false

    @Synchronized
    fun load(ctx: Context): List<TunnelConfig> {
        val f = file(ctx)
        val legacy = legacyFile(ctx)
        if (f.exists()) {
            try {
                val raw = f.readBytes()
                val result = parse(decrypt(raw))
                if (result.failed > 0) {
                    storeRecovered.value = true
                    unreadableRaw = result.failedRaw
                }
                if (result.configs.isEmpty() && result.failed == 0 && legacy.exists()) {
                    // An empty encrypted store must not hide a non-empty
                    // legacy file (partial migration / old empty save).
                    val legacyResult = runCatching { parse(legacy.readText()) }.getOrNull()
                    if (legacyResult != null && legacyResult.configs.isNotEmpty()) {
                        if (legacyResult.failed > 0) {
                            legacyMigrationFailed = true
                            unreadableRaw = legacyResult.failedRaw
                            storeRecovered.value = true
                            return fixSelected(ctx, legacyResult.configs)
                        }
                        save(ctx, legacyResult.configs)
                        return fixSelected(ctx, legacyResult.configs)
                    }
                }
                if (result.configs.isNotEmpty() || result.failed == 0) {
                    // Heal a v2 store back to the legacy format right
                    // away, so an older build installed later can still
                    // read it. Only when every config parsed: rewriting
                    // after a partial parse would drop the corrupt ones.
                    val isV2 = raw.size > formatMagic.size &&
                        formatMagic.indices.all { raw[it] == formatMagic[it] }
                    if (isV2 && result.failed == 0) {
                        runCatching { save(ctx, result.configs) }
                    }
                    return fixSelected(ctx, result.configs)
                }
                error("every stored config is corrupt")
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
                pruneBroken(ctx)
            }
        }
        if (!legacy.exists()) return emptyList()
        return try {
            val result = parse(legacy.readText())
            if (result.failed > 0) {
                // Partial migration would strand the unparsed configs if
                // the plaintext file were deleted; keep it and warn.
                legacyMigrationFailed = true
                unreadableRaw = result.failedRaw
                storeRecovered.value = true
                return fixSelected(ctx, result.configs)
            }
            // Migrate plaintext configs.json to encrypted storage. save()
            // verifies the encrypted copy before deleting the legacy file.
            save(ctx, result.configs)
            fixSelected(ctx, result.configs)
        } catch (e: Exception) {
            legacyMigrationFailed = true
            storeRecovered.value = true
            emptyList()
        }
    }

    /** selectedId must point at a config that exists, or the UI shows
     *  one config while the service refuses to start. */
    private fun fixSelected(ctx: Context, configs: List<TunnelConfig>): List<TunnelConfig> {
        if (configs.isNotEmpty()) {
            val sel = Settings.getLong(ctx, "selectedId", 0L)
            if (configs.none { it.id == sel }) {
                Settings.putLong(ctx, "selectedId", configs.first().id)
            }
        }
        return configs
    }

    @Synchronized
    fun save(ctx: Context, configs: List<TunnelConfig>) {
        val arr = JSONArray()
        configs.forEach { arr.put(toJson(it)) }
        // Preserve unreadable stored elements verbatim (same format):
        // saving the visible list must never delete what we cannot parse.
        unreadableRaw.forEach { raw ->
            runCatching { arr.put(JSONObject(raw)) }
        }
        val plain = arr.toString()
        val target = file(ctx)
        // Atomic replace: write a temp file, fsync it, verify it decrypts
        // back to the same text, then rename over the store without ever
        // deleting the target first (no window without a valid store).
        val tmp = File(ctx.filesDir, "configs.enc.tmp")
        java.io.FileOutputStream(tmp).use { out ->
            out.write(encrypt(plain))
            out.flush()
            out.channel.force(true)
        }
        check(decrypt(tmp.readBytes()) == plain) { "config store verify failed" }
        // Files.move needs API 26; on Android 7 renameTo within the same
        // directory is the same atomic replace.
        val moved = if (android.os.Build.VERSION.SDK_INT >= 26) {
            runCatching {
                java.nio.file.Files.move(
                    tmp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }.isSuccess || runCatching {
                java.nio.file.Files.move(
                    tmp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }.isSuccess
        } else {
            tmp.renameTo(target)
        }
        check(moved) { "config store rename failed" }
        runCatching {
            val fd = android.system.Os.open(
                ctx.filesDir.absolutePath, android.system.OsConstants.O_RDONLY, 0,
            )
            try { android.system.Os.fsync(fd) } finally { android.system.Os.close(fd) }
        }
        // Plaintext legacy is removed only after the encrypted copy is in
        // place and verified, and never after a failed migration.
        if (!legacyMigrationFailed) legacyFile(ctx).delete()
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

    /**
     * Strict on every path: unknown protocol/security or semantically
     * invalid values throw instead of silently downgrading. Own-store
     * loads recover per element (see parse), so one bad value skips one
     * config rather than bricking or weakening the rest.
     * [strictSecurity] is kept for call-site compatibility.
     */
    fun fromJson(o: JSONObject, strictSecurity: Boolean = false): TunnelConfig {
        val protocol = runCatching {
            Protocol.valueOf(o.optString("protocol", "VLESS").uppercase())
        }.getOrElse { throw IllegalArgumentException("Unknown protocol") }
        val security = runCatching {
            Security.valueOf(o.optString("security", "NONE").uppercase())
        }.getOrElse { throw IllegalArgumentException("Unknown security") }
        val networkRaw = o.optString("network", "tcp")
        val network = ConfigValidation.normalizeNetwork(networkRaw)
            ?: throw IllegalArgumentException("Unsupported network: $networkRaw")
        val cfg = TunnelConfig(
            id = o.optLong("id", 0L).takeIf { it > 0 } ?: newId(),
            name = o.optString("name", "Untitled"),
            server = o.optString("server"),
            port = if (o.has("port")) o.optInt("port", -1) else 443,
            protocol = protocol,
            security = security,
            detail = o.optString("detail"),
            pingMs = o.optInt("pingMs").coerceAtLeast(0),
            uuid = o.optString("uuid"), password = o.optString("password"),
            username = o.optString("username"), privateKey = o.optString("privateKey"),
            network = network, sni = o.optString("sni"),
            host = o.optString("host"), path = o.optString("path"),
            serviceName = o.optString("serviceName"),
            flow = o.optString("flow").lowercase(),
            fingerprint = o.optString("fingerprint", "chrome").lowercase()
                .ifBlank { "chrome" },
            publicKey = o.optString("publicKey"), shortId = o.optString("shortId"),
            spiderX = o.optString("spiderX"), alterId = o.optInt("alterId"),
            method = o.optString("method", "aes-256-gcm").lowercase(),
            encryption = o.optString("encryption", "none").let {
                if (it.startsWith("mlkem", true)) it else it.lowercase()
            },
            injectMode = o.optString("injectMode", "direct").lowercase(),
            payload = o.optString("payload"),
            proxyHost = o.optString("proxyHost"), proxyPort = o.optInt("proxyPort"),
            dnsttDomain = o.optString("dnsttDomain"), dnsttPubKey = o.optString("dnsttPubKey"),
            dnsServer = o.optString("dnsServer", "8.8.8.8:53"),
            locked = o.optBoolean("locked", false), expiresAt = o.optLong("expiresAt", 0L),
            allowInsecure = o.optBoolean("allowInsecure"),
            alpn = o.optString("alpn", "h2,http/1.1"),
            headerType = o.optString("headerType", "none").lowercase(),
            muxEnabled = o.optBoolean("muxEnabled"),
            bufferSize = o.optInt("bufferSize", 32768), injectPort = o.optInt("injectPort"),
        )
        ConfigValidation.error(cfg)?.let { throw IllegalArgumentException(it) }
        return cfg
    }
}

object Settings {
    // Keys whose loss to a process kill breaks state visibly; commit()
    // these, apply() the rest.
    private val critical = setOf(
        "selectedId", "perApp", "perAppMode", "perAppPackages",
        "killSwitch", "localPort", "dns1", "dns2",
    )
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun android.content.SharedPreferences.Editor.finish(key: String) {
        if (key in critical) commit() else apply()
    }
    fun getBool(ctx: Context, key: String, def: Boolean) = prefs(ctx).getBoolean(key, def)
    fun putBool(ctx: Context, key: String, v: Boolean) = prefs(ctx).edit().putBoolean(key, v).finish(key)
    fun getInt(ctx: Context, key: String, def: Int) = prefs(ctx).getInt(key, def)
    fun putInt(ctx: Context, key: String, v: Int) = prefs(ctx).edit().putInt(key, v).finish(key)
    fun getString(ctx: Context, key: String, def: String) = prefs(ctx).getString(key, def) ?: def
    fun putString(ctx: Context, key: String, v: String) = prefs(ctx).edit().putString(key, v).finish(key)
    fun getLong(ctx: Context, key: String, def: Long) = prefs(ctx).getLong(key, def)
    fun putLong(ctx: Context, key: String, v: Long) = prefs(ctx).edit().putLong(key, v).finish(key)
    fun getStringSet(ctx: Context, key: String): Set<String> =
        prefs(ctx).getStringSet(key, emptySet()) ?: emptySet()
    fun putStringSet(ctx: Context, key: String, v: Set<String>) =
        prefs(ctx).edit().putStringSet(key, v).finish(key)
}
