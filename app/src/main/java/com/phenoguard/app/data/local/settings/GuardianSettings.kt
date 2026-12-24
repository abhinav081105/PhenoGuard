package com.phenoguard.app.data.local.settings

import android.content.Context
import android.os.SystemClock
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.max

/**
 * Guardian profile + child-mode state, stored on-device (SharedPreferences).
 *
 * PIN storage: salted PBKDF2 (PBKDF2WithHmacSHA256, 100k iterations) — the
 * stored credential is `iterations$saltB64$hashB64`. A legacy plain-SHA-256
 * credential (pre-upgrade) is still accepted but transparently upgraded to
 * PBKDF2 on the next successful verification.
 *
 * Brute force: after 3 wrong PINs the app enforces an exponential backoff
 * (30s -> 1min -> 5min -> 10min). The counters survive restarts (prefs).
 *
 * Child-mode timing: stores BOTH a wall-clock end (survives reboots) and a
 * [SystemClock.elapsedRealtime] end (immune to user clock changes). A reboot
 * is detected from the monotonic timestamp going backwards, at which point the
 * wall-clock remainder is used instead.
 */
object GuardianSettings {

    private const val PREFS = "phenoguard_guardian"
    private const val KEY_NAME = "guardian_name"
    private const val KEY_PIN_HASH = "guardian_pin_hash"
    private const val KEY_APP_LOCK = "guardian_app_lock"
    private const val KEY_CHILD_ACTIVE = "child_mode_active"
    private const val KEY_CHILD_END_AT = "child_mode_end_at"
    private const val KEY_CHILD_END_ELAPSED = "child_mode_end_elapsed"
    private const val KEY_CHILD_DURATION = "child_mode_duration_min"
    private const val KEY_LAST_ELAPSED = "last_elapsed_marker"
    private const val KEY_PIN_FAILS = "pin_fail_count"
    private const val KEY_PIN_LOCK_UNTIL = "pin_lock_until"
    private const val KEY_WARNED_MASK = "warned_threshold_mask"

    private const val PBKDF2_ITERATIONS = 100_000
    private const val SALT_BYTES = 16

    /** In-memory marker so prefs aren't rewritten every countdown tick. */
    private var lastElapsedMarker: Long = -1L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasProfile(context: Context): Boolean =
        prefs(context).getString(KEY_NAME, null) != null &&
            prefs(context).getString(KEY_PIN_HASH, null) != null

    fun name(context: Context): String =
        prefs(context).getString(KEY_NAME, null) ?: "Guardian"

    fun setProfile(context: Context, name: String, pin: String) {
        prefs(context).edit()
            .putString(KEY_NAME, name.trim().ifEmpty { "Guardian" })
            .putString(KEY_PIN_HASH, encodeCredential(pin))
            .apply()
    }

    // ── PIN verification (PBKDF2 + brute-force lockout) ─────────────────────────

    /** Milliseconds until the next attempt is allowed (0 = allowed now). */
    fun pinLockRemainingMs(context: Context): Long {
        val until = prefs(context).getLong(KEY_PIN_LOCK_UNTIL, 0L)
        return max(0L, until - System.currentTimeMillis())
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        if (pinLockRemainingMs(context) > 0) return false
        if (pin.length != 4) return false
        val ok = matchStored(context, pin)
        if (ok) {
            clearFailures(context)
        } else {
            recordFailure(context)
        }
        return ok
    }

    private fun matchStored(context: Context, pin: String): Boolean {
        val stored = prefs(context).getString(KEY_PIN_HASH, null) ?: return false
        val ok = if (stored.contains("$")) {
            verifyPbkdf2(pin, stored)
        } else {
            // Legacy: plain SHA-256 hex (pre-upgrade build).
            MessageDigest.isEqual(
                stored.toByteArray(),
                MessageDigest.getInstance("SHA-256").digest(pin.toByteArray()).joinToString("") { "%02x".format(it) }
                    .toByteArray()
            )
        }
        if (ok && stored.contains("$").not()) {
            // Upgrade legacy credential to salted PBKDF2 on first successful verify.
            prefs(context).edit().putString(KEY_PIN_HASH, encodeCredential(pin)).apply()
        }
        return ok
    }

    private fun recordFailure(context: Context) {
        val fails = prefs(context).getInt(KEY_PIN_FAILS, 0) + 1
        val edit = prefs(context).edit().putInt(KEY_PIN_FAILS, fails)
        if (fails >= 3) {
            val backoffMs = when (fails) {
                3 -> 30_000L
                4 -> 60_000L
                5 -> 300_000L
                else -> 600_000L
            }
            edit.putLong(KEY_PIN_LOCK_UNTIL, System.currentTimeMillis() + backoffMs)
        }
        edit.apply()
    }

    private fun clearFailures(context: Context) {
        prefs(context).edit()
            .putInt(KEY_PIN_FAILS, 0)
            .putLong(KEY_PIN_LOCK_UNTIL, 0L)
            .apply()
    }

    private fun encodeCredential(pin: String): String {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val dk = pbkdf2(pin, salt)
        return "$PBKDF2_ITERATIONS$${Base64.getEncoder().encodeToString(salt)}$${Base64.getEncoder().encodeToString(dk)}"
    }

    private fun verifyPbkdf2(pin: String, stored: String): Boolean {
        val parts = stored.split("$")
        if (parts.size != 3) return false
        val iterations = parts[0].toIntOrNull() ?: return false
        val salt = Base64.getDecoder().decode(parts[1])
        val expected = Base64.getDecoder().decode(parts[2])
        val actual = pbkdf2(pin, salt, iterations)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun pbkdf2(pin: String, salt: ByteArray, iterations: Int = PBKDF2_ITERATIONS): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    // ── App lock ────────────────────────────────────────────────────────────────

    fun appLockEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APP_LOCK, true)

    fun setAppLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_APP_LOCK, enabled).apply()
    }

    // ── Child mode (wall clock + monotonic elapsed, reboot-aware) ───────────────

    fun childModeActive(context: Context): Boolean = childRemainingMillis(context) > 0L

    fun childDurationMinutes(context: Context): Int =
        prefs(context).getInt(KEY_CHILD_DURATION, 30)

    fun childEndAt(context: Context): Long =
        prefs(context).getLong(KEY_CHILD_END_AT, 0L)

    fun startChildMode(context: Context, minutes: Int) {
        val m = minutes.coerceIn(1, 120)
        val nowElapsed = SystemClock.elapsedRealtime()
        prefs(context).edit()
            .putBoolean(KEY_CHILD_ACTIVE, true)
            .putInt(KEY_CHILD_DURATION, m)
            .putLong(KEY_CHILD_END_AT, System.currentTimeMillis() + m * 60_000L)
            .putLong(KEY_CHILD_END_ELAPSED, nowElapsed + m * 60_000L)
            .putLong(KEY_LAST_ELAPSED, nowElapsed)
            // A new session starts a clean warning ledger.
            .putInt(KEY_WARNED_MASK, 0)
            .apply()
        lastElapsedMarker = nowElapsed
    }

    // ── Warning bookkeeping (once per session, survives process death) ───────

    /** True when this reminder threshold has not fired yet in this session. */
    fun shouldWarn(context: Context, thresholdMinutes: Int): Boolean {
        val bit = when (thresholdMinutes) {
            15 -> 1
            5 -> 2
            0 -> 4
            else -> return false
        }
        val mask = prefs(context).getInt(KEY_WARNED_MASK, 0)
        return mask and bit == 0
    }

    fun markWarned(context: Context, thresholdMinutes: Int) {
        val bit = when (thresholdMinutes) {
            15 -> 1
            5 -> 2
            0 -> 4
            else -> return
        }
        val mask = prefs(context).getInt(KEY_WARNED_MASK, 0)
        prefs(context).edit().putInt(KEY_WARNED_MASK, mask or bit).apply()
    }

    /** Full local wipe used by Settings → Reset setup (PIN protected). */
    fun wipeProfile(context: Context) {
        prefs(context).edit().clear().apply()
        lastElapsedMarker = -1L
    }

    fun endChildMode(context: Context) {
        val nowElapsed = SystemClock.elapsedRealtime()
        prefs(context).edit()
            .putBoolean(KEY_CHILD_ACTIVE, false)
            .putLong(KEY_CHILD_END_AT, 0L)
            .putLong(KEY_CHILD_END_ELAPSED, 0L)
            .putLong(KEY_LAST_ELAPSED, nowElapsed)
            .apply()
        lastElapsedMarker = nowElapsed
    }

    /**
     * Monotonic, tamper-resistant remaining time. Uses `elapsedRealtime()` so a
     * child changing the system clock cannot shorten/extend the timer. After a
     * reboot (detected via the marker going backwards) falls back to the wall
     * clock remainder, which survives reboots.
     */
    fun childRemainingMillis(context: Context): Long {
        val p = prefs(context)
        if (!p.getBoolean(KEY_CHILD_ACTIVE, false)) return 0L
        val nowElapsed = SystemClock.elapsedRealtime()
        if (lastElapsedMarker < 0) lastElapsedMarker = p.getLong(KEY_LAST_ELAPSED, nowElapsed)
        val rebooted = nowElapsed + 5_000L < lastElapsedMarker
        if (rebooted || nowElapsed - lastElapsedMarker > 60_000L) {
            p.edit().putLong(KEY_LAST_ELAPSED, nowElapsed).apply()
            lastElapsedMarker = nowElapsed
        }
        return if (rebooted) {
            p.getLong(KEY_CHILD_END_AT, 0L) - System.currentTimeMillis()
        } else {
            p.getLong(KEY_CHILD_END_ELAPSED, 0L) - nowElapsed
        }
    }
}