package app.nextunnel.engine

import app.nextunnel.data.ConfigStore
import app.nextunnel.data.SecureTime
import app.nextunnel.model.TunnelConfig
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Encrypted config file (.nex / nex://). */
object NexFile {
    init { System.loadLibrary("nexfile") }
    private external fun nativeShare(index: Int, certHash: ByteArray): ByteArray

    @Volatile
    private var certHash: ByteArray = ByteArray(32)

    @Volatile
    private var appContext: android.content.Context? = null

    /** Why the last import failed, for UI to show instead of silence. */
    @Volatile
    var lastImportError: String? = null
        private set

    /** Call once from MainActivity so release builds can unmask the
     *  certificate-bound key share. */
    fun init(context: android.content.Context) {
        appContext = context.applicationContext
        certHash = runCatching {
            val pm = context.packageManager
            val certs = if (android.os.Build.VERSION.SDK_INT >= 28) {
                pm.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES,
                ).signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.GET_SIGNATURES,
                ).signatures
            }
            val der = certs?.firstOrNull()?.toByteArray()
                ?: error("no signing certificate found")
            java.security.MessageDigest.getInstance("SHA-256").digest(der)
        }.getOrElse {
            TunnelState.log("WARN", "NexFile: signing certificate unavailable, .nex import may fail")
            ByteArray(32)
        }
    }

    private fun assembleKey(): ByteArray {
        val key = ByteArray(32)
        for (i in 0 until 8) {
            val share = nativeShare(i, certHash)
            require(share.size == 32) { "invalid key share" }
            for (j in 0 until 32) key[j] = (key[j].toInt() xor share[j].toInt()).toByte()
            share.fill(0)
        }
        return key
    }

    private fun cipher(mode: Int, nonce: ByteArray, header: ByteArray): Cipher {
        val key = assembleKey()
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            c.updateAAD(header)
            return c
        } finally {
            key.fill(0)
        }
    }

    private val MAGIC = byteArrayOf('N'.code.toByte(), 'E'.code.toByte(), 'X'.code.toByte(), '1'.code.toByte())

    /** Strip empty/default fields so links and QR codes stay short. */
    private fun compact(o: JSONObject): JSONObject {
        val defaults = mapOf<String, Any>(
            "pingMs" to 0, "uuid" to "", "password" to "", "username" to "",
            "privateKey" to "", "network" to "tcp", "sni" to "", "host" to "",
            "path" to "", "serviceName" to "", "flow" to "",
            "fingerprint" to "chrome", "publicKey" to "", "shortId" to "",
            "spiderX" to "", "alterId" to 0, "method" to "aes-256-gcm",
            "encryption" to "none", "injectMode" to "direct", "payload" to "",
            "proxyHost" to "", "proxyPort" to 0, "dnsttDomain" to "",
            "dnsttPubKey" to "", "dnsServer" to "8.8.8.8:53",
            "allowInsecure" to false, "alpn" to "h2,http/1.1",
            "headerType" to "none", "muxEnabled" to false,
            "bufferSize" to 32768, "injectPort" to 0,
            "locked" to false, "expiresAt" to 0,
        )
        val out = JSONObject()
        o.keys().forEach { k ->
            val v = o.get(k)
            val d = defaults[k]
            val isDefault = d != null && when {
                v is Number && d is Number -> v.toLong() == d.toLong()
                else -> v == d
            }
            if (!isDefault) out.put(k, v)
        }
        return out
    }

    private fun gzip(data: ByteArray): ByteArray {
        val bos = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    /** Gzip payloads must decompress cleanly within the cap; a corrupt
     *  or oversized gzip is an error, never silently treated as plain.
     *  Non-gzip data is the legacy uncompressed payload. */
    private fun gunzip(data: ByteArray): ByteArray {
        val isGzip = data.size > 2 &&
            data[0] == 0x1f.toByte() && data[1] == 0x8b.toByte()
        if (!isGzip) {
            require(data.size <= 2_000_000) { "payload too large" }
            return data
        }
        return java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(data)).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                require(out.size() <= 2_000_000) { "payload too large" }
            }
            out.toByteArray()
        }
    }

    fun isNexFile(bytes: ByteArray): Boolean =
        bytes.size > 6 && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    /** Format version from the plaintext header, or 0 if unreadable. */
    fun headerVersion(bytes: ByteArray): Int = runCatching {
        if (!isNexFile(bytes)) return 0
        val headerLen = ((bytes[4].toInt() and 0xFF) shl 8) or (bytes[5].toInt() and 0xFF)
        JSONObject(String(bytes.copyOfRange(6, 6 + headerLen), Charsets.UTF_8))
            .optInt("v", 0)
    }.getOrDefault(0)

    fun export(config: TunnelConfig, lockedIn: Boolean, expiresAtIn: Long): ByteArray {
        // Never weaken existing protection through re-export.
        val locked = lockedIn || config.locked
        val expiresAt = listOf(expiresAtIn, config.expiresAt).filter { it > 0 }.minOrNull() ?: 0L
        // Minimal plaintext metadata: name/locked/expiry live only in
        // the encrypted payload (older builds read them from there too).
        val issuedAt = System.currentTimeMillis()
        val header = JSONObject()
            .put("v", 2)
            .put("keyId", "k2")
            .put("issuedAt", issuedAt)
            .toString().toByteArray(Charsets.UTF_8)
        val payloadJson = compact(
            ConfigStore.toJson(config.copy(locked = locked, expiresAt = expiresAt)),
        ).put("_issuedAt", issuedAt)
        val payload = gzip(payloadJson.toString().toByteArray(Charsets.UTF_8))
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val ct = cipher(Cipher.ENCRYPT_MODE, nonce, header).doFinal(payload)
        return MAGIC +
            byteArrayOf((header.size shr 8).toByte(), header.size.toByte()) +
            header + nonce + ct
    }

    /** Header sanity: exact format/key, sane expiry and issue time.
     *  The header is GCM AAD, so these values cannot be forged without
     *  breaking decryption; this rejects nonsense even before that. */
    private fun validHeader(h: JSONObject): Boolean {
        if (h.optInt("v", 0) != 2) return false
        if (h.optString("keyId", "") != "k2") return false
        val expiresAt = h.optLong("expiresAt", 0L)
        if (expiresAt < 0) return false
        val issuedAt = h.optLong("issuedAt", 0L)
        if (issuedAt < 0) return false
        if (expiresAt > 0 && issuedAt > 0 && issuedAt > expiresAt) return false
        val wall = System.currentTimeMillis()
        // Reject absurd futures instead of letting them poison SecureTime.
        if (issuedAt > wall + 2L * 365 * 24 * 3600_000L) return false
        if (expiresAt > wall + 10L * 365 * 24 * 3600_000L) return false
        if (issuedAt > 0 && expiresAt > issuedAt + 10L * 365 * 24 * 3600_000L) return false
        return true
    }

    private class Decrypted(val header: JSONObject, val payload: ByteArray)

    private fun decryptPayload(bytes: ByteArray): Decrypted {
        require(bytes.size <= 4_000_000) { ".nex file too large" }
        require(isNexFile(bytes)) { "not a .nex file" }
        val headerLen = ((bytes[4].toInt() and 0xFF) shl 8) or (bytes[5].toInt() and 0xFF)
        require(headerLen in 2..4096 && bytes.size > 6 + headerLen + 12 + 16) {
            "bad .nex layout"
        }
        val header = bytes.copyOfRange(6, 6 + headerLen)
        val nonce = bytes.copyOfRange(6 + headerLen, 6 + headerLen + 12)
        val ct = bytes.copyOfRange(6 + headerLen + 12, bytes.size)
        val h = JSONObject(String(header, Charsets.UTF_8))
        require(validHeader(h)) { "bad .nex header" }
        val payload = gunzip(cipher(Cipher.DECRYPT_MODE, nonce, header).doFinal(ct))
        return Decrypted(h, payload)
    }

    private fun applyHeader(
        cfg: TunnelConfig,
        h: JSONObject,
        payloadIssuedAt: Long,
        context: android.content.Context?,
    ): TunnelConfig {
        val issuedAt = maxOf(h.optLong("issuedAt", 0L), payloadIssuedAt)
        val ctx = context ?: appContext
        if (ctx != null && issuedAt > 0) SecureTime.observeIssuedAt(ctx, issuedAt)
        return cfg.copy(
            id = ConfigStore.newId(),
            locked = cfg.locked || h.optBoolean("locked", false),
            expiresAt = listOf(cfg.expiresAt, h.optLong("expiresAt", 0L))
                .filter { it > 0 }.minOrNull() ?: 0L,
        )
    }

    fun importAll(bytes: ByteArray): List<TunnelConfig> = runCatching {
        lastImportError = null
        val decrypted = decryptPayload(bytes)
        val text = String(decrypted.payload, Charsets.UTF_8).trim()
        if (text.startsWith("[")) {
            val arr = org.json.JSONArray(text)
            require(arr.length() in 1..100) { "too many configs in .nex file" }
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val cfg = ConfigStore.fromJson(obj, strictSecurity = true)
                applyHeader(cfg, decrypted.header, obj.optLong("_issuedAt", 0L), null)
            }
        } else {
            val obj = JSONObject(text)
            val cfg = ConfigStore.fromJson(obj, strictSecurity = true)
            listOf(applyHeader(cfg, decrypted.header, obj.optLong("_issuedAt", 0L), null))
        }
    }.getOrElse {
        lastImportError = it.message ?: "Invalid .nex file"
        emptyList()
    }

    /** nex:// quick-setup link: base64url of the .nex bytes. */
    fun toLink(config: TunnelConfig, locked: Boolean, expiresAt: Long): String =
        "nex://" + android.util.Base64.encodeToString(
            export(config, locked, expiresAt),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
        )

    fun fromLink(link: String): TunnelConfig? = runCatching {
        require(link.length <= 6_000_000) { "nex link too large" }
        // Chat apps may wrap long links with real line breaks.
        val data = link.trim().removePrefix("nex://").filterNot { it.isWhitespace() }
        val bytes = android.util.Base64.decode(
            data, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP,
        )
        import(bytes)
    }.getOrNull()

    /** Returns the config, or null if the file is invalid/tampered. */
    fun import(bytes: ByteArray): TunnelConfig? = runCatching {
        lastImportError = null
        val decrypted = decryptPayload(bytes)
        val obj = JSONObject(String(decrypted.payload, Charsets.UTF_8))
        val cfg = ConfigStore.fromJson(obj, strictSecurity = true)
        applyHeader(cfg, decrypted.header, obj.optLong("_issuedAt", 0L), null)
    }.getOrElse {
        lastImportError = it.message ?: "Invalid .nex file"
        null
    }
}
