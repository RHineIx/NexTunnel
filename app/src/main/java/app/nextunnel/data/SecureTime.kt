package app.nextunnel.data

import android.content.Context
import android.os.SystemClock
import android.util.Base64

/**
 * Wall clock guarded against rollback, so turning the device clock back
 * cannot extend an expired config.
 *
 * Two anchors, both persisted encrypted with a non-exportable Android
 * Keystore key (plain prefs could be edited to rewind them):
 *  - maxSeen: the largest wall time ever observed; effective time never
 *    goes below it (minus a small tolerance for legitimate corrections).
 *  - (wall, elapsedRealtime) pair: within one boot, elapsedRealtime only
 *    moves forward, so expected wall = storedWall + elapsed delta. A
 *    rolled-back clock reads below that and is overridden.
 * After a reboot elapsedRealtime resets; the pair is then re-anchored and
 * maxSeen remains the floor.
 */
object SecureTime {
    private const val TOLERANCE_MS = 5 * 60_000L

    private fun key(): javax.crypto.SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry("nextunnel-time", null) as? java.security.KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }
        val gen = javax.crypto.KeyGenerator.getInstance(
            android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        )
        gen.init(
            android.security.keystore.KeyGenParameterSpec.Builder(
                "nextunnel-time",
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                    android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun seal(plain: String): String {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(
            cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP,
        )
    }

    private fun unseal(stored: String): String? = runCatching {
        val data = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE, key(),
            javax.crypto.spec.GCMParameterSpec(128, data.copyOfRange(0, 12)),
        )
        String(cipher.doFinal(data.copyOfRange(12, data.size)), Charsets.UTF_8)
    }.getOrNull()

    @Synchronized
    fun now(ctx: Context): Long {
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val stored = Settings.getString(ctx, "secureTime", "")
        var maxSeen = Settings.getLong(ctx, "maxSeenTime", 0L) // legacy floor
        var expected = 0L
        if (stored.isNotBlank()) {
            val parts = unseal(stored)?.split(":")?.mapNotNull { it.toLongOrNull() }
            if (parts != null && parts.size == 3) {
                val (storedWall, storedElapsed, storedMax) = parts
                maxSeen = maxOf(maxSeen, storedMax)
                // Same boot only: elapsedRealtime never decreases within one.
                if (elapsed >= storedElapsed) expected = storedWall + (elapsed - storedElapsed)
            }
        }
        val effective = maxOf(wall, expected, maxSeen - TOLERANCE_MS)
        val newMax = maxOf(maxSeen, effective)
        Settings.putString(ctx, "secureTime", seal("$effective:$elapsed:$newMax"))
        if (newMax > Settings.getLong(ctx, "maxSeenTime", 0L)) {
            Settings.putLong(ctx, "maxSeenTime", newMax)
        }
        return effective
    }

    fun isExpired(ctx: Context, expiresAt: Long): Boolean =
        expiresAt > 0 && now(ctx) > expiresAt
}
