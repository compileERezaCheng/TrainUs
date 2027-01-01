package com.compileerezacheng.trainus.data

import android.content.Context
import java.security.MessageDigest
import java.util.Locale

private const val MAX_COOLDOWN_MS = 15 * 60_000L

/** The third failure in a row waits one minute, and each one after that doubles the wait up to 15 minutes. */
internal fun signInCooldownMillis(failures: Int): Long =
    if (failures < 3) 0 else (60_000L shl (failures - 3).coerceAtMost(4)).coerceAtMost(MAX_COOLDOWN_MS)

/** Counts failed password sign-ins per email on this device. The emails are stored as hashes. */
internal class SignInLimiter(context: Context) {
    private val preferences = context.getSharedPreferences("sign-in-limits", Context.MODE_PRIVATE)

    fun lockedUntil(email: String, now: Long = System.currentTimeMillis()): Long {
        val until = preferences.getLong("${key(email)}.until", 0)
        // A longer wait than the maximum means that the device clock was moved back.
        return if (until - now in 1..MAX_COOLDOWN_MS) until else 0
    }

    fun recordFailure(email: String, now: Long = System.currentTimeMillis()) {
        val key = key(email)
        val failures = preferences.getInt("$key.failures", 0) + 1
        preferences.edit()
            .putInt("$key.failures", failures)
            .putLong("$key.until", now + signInCooldownMillis(failures))
            .apply()
    }

    fun reset(email: String) {
        val key = key(email)
        preferences.edit().remove("$key.failures").remove("$key.until").apply()
    }

    private fun key(email: String) = MessageDigest.getInstance("SHA-256")
        .digest(email.trim().lowercase(Locale.ROOT).toByteArray())
        .joinToString("") { "%02x".format(Locale.ROOT, it) }
}
