package app.nextunnel.engine

import app.nextunnel.data.ConfigStore
import app.nextunnel.model.TunnelConfig
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * .nex config file: AES-256-GCM encrypted, key assembled inside the
 * native libnexfile.so (never present as a plain string in dex).
 * Layout: magic "NEX1" | headerLen(2B BE) | header JSON | nonce(12B) | ciphertext
 * Header: {v, name, locked, expiresAt} — also bound as GCM AAD so it
 * cannot be tampered with (e.g. extending expiry) without breaking auth.
 */
object NexFile {
    init { System.loadLibrary("nexfile") }
    private external fun nativeKey(): ByteArray

    private val MAGIC = byteArrayOf('N'.code.toByte(), 'E'.code.toByte(), 'X'.code.toByte(), '1'.code.toByte())

    fun isNexFile(bytes: ByteArray): Boolean =
        bytes.size > 6 && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    fun export(config: TunnelConfig, locked: Boolean, expiresAt: Long): ByteArray {
        val header = JSONObject()
            .put("v", 1)
            .put("name", config.name)
            .put("locked", locked)
            .put("expiresAt", expiresAt)
            .toString().toByteArray(Charsets.UTF_8)
        val payload = ConfigStore.toJson(config.copy(locked = locked, expiresAt = expiresAt))
            .toString().toByteArray(Charsets.UTF_8)
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(nativeKey(), "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(header)
        val ct = cipher.doFinal(payload)
        return MAGIC +
            byteArrayOf((header.size shr 8).toByte(), header.size.toByte()) +
            header + nonce + ct
    }

    /** Backup of several configs in one .nex file. */
    fun exportAll(configs: List<TunnelConfig>): ByteArray {
        val header = JSONObject()
            .put("v", 1).put("name", "backup")
            .put("locked", false).put("expiresAt", 0L)
            .toString().toByteArray(Charsets.UTF_8)
        val arr = org.json.JSONArray()
        configs.forEach { arr.put(ConfigStore.toJson(it)) }
        val payload = arr.toString().toByteArray(Charsets.UTF_8)
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(nativeKey(), "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(header)
        return MAGIC +
            byteArrayOf((header.size shr 8).toByte(), header.size.toByte()) +
            header + nonce + cipher.doFinal(payload)
    }

    fun importAll(bytes: ByteArray): List<TunnelConfig> {
        val single = import(bytes)
        if (single != null) return listOf(single)
        return runCatching {
            val headerLen = ((bytes[4].toInt() and 0xFF) shl 8) or (bytes[5].toInt() and 0xFF)
            val header = bytes.copyOfRange(6, 6 + headerLen)
            val nonce = bytes.copyOfRange(6 + headerLen, 6 + headerLen + 12)
            val ct = bytes.copyOfRange(6 + headerLen + 12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(nativeKey(), "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(header)
            val arr = org.json.JSONArray(String(cipher.doFinal(ct), Charsets.UTF_8))
            (0 until arr.length()).map { i ->
                ConfigStore.fromJson(arr.getJSONObject(i))
                    .copy(id = System.currentTimeMillis() + i)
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
        val data = link.trim().removePrefix("nex://")
        val bytes = android.util.Base64.decode(
            data, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP,
        )
        import(bytes)
    }.getOrNull()

    /** Returns the config, or null if the file is invalid/tampered. */
    fun import(bytes: ByteArray): TunnelConfig? = runCatching {
        if (!isNexFile(bytes)) return null
        val headerLen = ((bytes[4].toInt() and 0xFF) shl 8) or (bytes[5].toInt() and 0xFF)
        val header = bytes.copyOfRange(6, 6 + headerLen)
        val nonce = bytes.copyOfRange(6 + headerLen, 6 + headerLen + 12)
        val ct = bytes.copyOfRange(6 + headerLen + 12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(nativeKey(), "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(header)
        val payload = cipher.doFinal(ct)
        val cfg = ConfigStore.fromJson(JSONObject(String(payload, Charsets.UTF_8)))
        val h = JSONObject(String(header, Charsets.UTF_8))
        cfg.copy(
            id = System.currentTimeMillis(),
            locked = h.optBoolean("locked", false),
            expiresAt = h.optLong("expiresAt", 0L),
        )
    }.getOrNull()
}
