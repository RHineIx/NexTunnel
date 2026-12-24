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
    // Anchors are cached in memory and persisted at most this often:
    // now() is called every few seconds by the VPN monitor, and a
    // Keystore seal + prefs write per call is pure battery/IO waste.
    private const val PERSIST_INTERVAL_MS = 3 * 60_000L
    // A forward wall-clock jump beyond the elapsedRealtime expectation
    // is only believed after it stays consistent this long, so one bad
    // NTP/manual excursion cannot permanently poison maxSeen (which
    // would make every config read expired forever).
    private const val JUMP_CONFIRM_MS = 60_000L

    private var loaded = false
    private var anchorWall = 0L
    private var anchorElapsed = 0L
    private var maxSeen = 0L
    private var lastPersistElapsed = 0L
    private var suspectOffset = 0L
    private var suspectSinceElapsed = 0L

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

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        lastPersistElapsed = SystemClock.elapsedRealtime() - PERSIST_INTERVAL_MS
        maxSeen = Settings.getLong(ctx, "maxSeenTime", 0L) // legacy floor
        val stored = Settings.getString(ctx, "secureTime", "")
        if (stored.isNotBlank()) {
            val parts = unseal(stored)?.split(":")?.mapNotNull { it.toLongOrNull() }
            if (parts != null && parts.size == 3) {
                anchorWall = parts[0]
                anchorElapsed = parts[1]
                maxSeen = maxOf(maxSeen, parts[2])
            }
        }
    }

    /** Persist the cached anchor now (commit, not apply: an async write
     *  lost to process kill would reopen a rollback window). */
    @Synchronized
    fun persist(ctx: Context) {
        if (!loaded || anchorWall == 0L) return
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putString("secureTime", seal("$anchorWall:$anchorElapsed:$maxSeen"))
            .putLong("maxSeenTime", maxSeen)
            .commit()
        lastPersistElapsed = SystemClock.elapsedRealtime()
    }

    @Synchronized
    fun now(ctx: Context): Long {
        load(ctx)
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        // Same boot only: elapsedRealtime never decreases within one.
        val expected = if (anchorWall > 0 && elapsed >= anchorElapsed) {
            anchorWall + (elapsed - anchorElapsed)
        } else 0L
        var trustedWall = wall
        if (expected > 0 && wall > expected + TOLERANCE_MS) {
            // Forward jump: cap at expected+tolerance until the same
            // offset is observed consistently for JUMP_CONFIRM_MS.
            val offset = wall - expected
            when {
                suspectOffset == 0L ||
                    kotlin.math.abs(offset - suspectOffset) > TOLERANCE_MS -> {
                    suspectOffset = offset
                    suspectSinceElapsed = elapsed
                    trustedWall = expected + TOLERANCE_MS
                }
                elapsed - suspectSinceElapsed >= JUMP_CONFIRM_MS -> {
                    suspectOffset = 0L // confirmed: believe the wall clock
                }
                else -> trustedWall = expected + TOLERANCE_MS
            }
        } else {
            suspectOffset = 0L
        }
        val effective = maxOf(trustedWall, expected, maxSeen - TOLERANCE_MS)
        maxSeen = maxOf(maxSeen, effective)
        anchorWall = effective
        anchorElapsed = elapsed
        if (elapsed - lastPersistElapsed >= PERSIST_INTERVAL_MS) persist(ctx)
        return effective
    }

    fun isExpired(ctx: Context, expiresAt: Long): Boolean =
        expiresAt > 0 && now(ctx) > expiresAt
}
