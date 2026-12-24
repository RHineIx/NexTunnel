package app.nextunnel.engine

import app.nextunnel.data.ConfigStore
import app.nextunnel.model.TunnelConfig
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * .nex config file: AES-256-GCM encrypted. The master key is injected
 * at build time from a CI secret and compiled into libnexfile.so as 8
 * scattered XOR shares (see tools/gen-nexfile-key.py); it never exists
 * in this repository. Shares are fetched one by one and combined in
 * memory, and the last share is bound to the release signing
 * certificate, so a repackaged APK derives the wrong key.
 * Layout: magic "NEX1" | headerLen(2B BE) | header JSON | nonce(12B) | ciphertext
 * Header: {v, keyId, name, locked, expiresAt} — also bound as GCM AAD
 * so it cannot be tampered with (e.g. extending expiry) without
 * breaking auth. Format v2 rotated the key after v1's key had been
 * committed to the public repository; v1 files no longer import.
 */
object NexFile {
    init { System.loadLibrary("nexfile") }
    private external fun nativeShare(index: Int, certHash: ByteArray): ByteArray

    @Volatile
    private var certHash: ByteArray = ByteArray(32)

    /** Call once from MainActivity so release builds can unmask the
     *  certificate-bound key share. */
    fun init(context: android.content.Context) {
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

    private fun gunzip(data: ByteArray): ByteArray = runCatching {
        java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(data)).use { input ->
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
    }.getOrDefault(data)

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
        val header = JSONObject()
            .put("v", 2)
            .put("keyId", "k2")
            .put("name", config.name)
            .put("locked", locked)
            .put("expiresAt", expiresAt)
            .put("issuedAt", System.currentTimeMillis())
            .toString().toByteArray(Charsets.UTF_8)
        val payload = gzip(
            compact(ConfigStore.toJson(config.copy(locked = locked, expiresAt = expiresAt)))
                .toString().toByteArray(Charsets.UTF_8),
        )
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
        return true
    }

    fun importAll(bytes: ByteArray): List<TunnelConfig> {
        val single = import(bytes)
        if (single != null) return listOf(single)
        return runCatching {
            val headerLen = ((bytes[4].toInt() and 0xFF) shl 8) or (bytes[5].toInt() and 0xFF)
            require(headerLen in 2..4096 && bytes.size > 6 + headerLen + 12 + 16) { "bad .nex layout" }
            val header = bytes.copyOfRange(6, 6 + headerLen)
            val nonce = bytes.copyOfRange(6 + headerLen, 6 + headerLen + 12)
            val ct = bytes.copyOfRange(6 + headerLen + 12, bytes.size)
            val arr = org.json.JSONArray(
                String(gunzip(cipher(Cipher.DECRYPT_MODE, nonce, header).doFinal(ct)), Charsets.UTF_8),
            )
            val h = JSONObject(String(header, Charsets.UTF_8))
            if (!validHeader(h)) return emptyList()
            (0 until arr.length()).map { i ->
                // Header protection applies to every config in the file,
                // exactly as in single import; payload values can only
                // strengthen it, never weaken it.
                val cfg = ConfigStore.fromJson(arr.getJSONObject(i), strictSecurity = true)
                cfg.copy(
                    id = System.currentTimeMillis() + i,
                    locked = cfg.locked || h.optBoolean("locked", false),
                    expiresAt = listOf(cfg.expiresAt, h.optLong("expiresAt", 0L))
                        .filter { it > 0 }.minOrNull() ?: 0L,
                )
            }
        }.getOrDefault(emptyList())
    }

    /** nex:// quick-setup link: base64url of the .nex bytes. */
    fun toLink(config: TunnelConfig, locked: Boolean, expiresAt: Long): String =
        "nex://" + android.util.Base64.encodeToString(
            export(config, locked, expiresAt),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
        )

    fun fromLink(link: String): TunnelConfig? = runCatching {
        // Chat apps may wrap long links with real line breaks.
        val data = link.trim().removePrefix("nex://").filterNot { it.isWhitespace() }
        val bytes = android.util.Base64.decode(
            data, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP,
        )
        import(bytes)
    }.getOrNull()

    /** Returns the config, or null if the file is invalid/tampered. */
    fun import(bytes: ByteArray): TunnelConfig? = runCatching {
        if (!isNexFile(bytes)) return null
        val headerLen = ((bytes[4].toInt() and 0xFF) shl 8) or (bytes[5].toInt() and 0xFF)
        require(headerLen in 2..4096 && bytes.size > 6 + headerLen + 12 + 16) { "bad .nex layout" }
        val header = bytes.copyOfRange(6, 6 + headerLen)
        val nonce = bytes.copyOfRange(6 + headerLen, 6 + headerLen + 12)
        val ct = bytes.copyOfRange(6 + headerLen + 12, bytes.size)
        val h = JSONObject(String(header, Charsets.UTF_8))
        if (!validHeader(h)) return null
        val payload = gunzip(cipher(Cipher.DECRYPT_MODE, nonce, header).doFinal(ct))
        val cfg = ConfigStore.fromJson(JSONObject(String(payload, Charsets.UTF_8)), strictSecurity = true)
        cfg.copy(
            id = System.currentTimeMillis(),
            locked = cfg.locked || h.optBoolean("locked", false),
            expiresAt = listOf(cfg.expiresAt, h.optLong("expiresAt", 0L))
                .filter { it > 0 }.minOrNull() ?: 0L,
        )
    }.getOrNull()
}
