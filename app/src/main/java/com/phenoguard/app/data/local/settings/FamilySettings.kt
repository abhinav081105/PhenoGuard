package com.phenoguard.app.data.local.settings

import android.content.Context
import java.security.SecureRandom
import java.util.UUID

/**
 * Local family pairing state: device identity + shared pairing code.
 * No internet involvement - the code is just a shared secret exchanged offline.
 * Generated codes are rotated per session and expire after 5 minutes.
 */
object FamilySettings {

    private const val PREFS = "phenoguard_family"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_FAMILY_CODE = "family_code"
    private const val KEY_FAMILY_GOAL = "family_goal_minutes"
    private const val KEY_PENDING_CODE = "pending_code"
    private const val KEY_PENDING_CODE_EXPIRES = "pending_code_expires"
    private const val PENDING_CODE_TTL_MS = 5 * 60_000L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun deviceId(context: Context): String {
        val prefs = prefs(context)
        prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    fun familyCode(context: Context): String? =
        prefs(context).getString(KEY_FAMILY_CODE, null)

    fun setFamilyCode(context: Context, code: String?) {
        prefs(context).edit().putString(KEY_FAMILY_CODE, code).apply()
    }

    fun isPaired(context: Context): Boolean = familyCode(context) != null

    fun familyGoalMinutes(context: Context): Int = prefs(context).getInt(KEY_FAMILY_GOAL, 240)

    fun setFamilyGoalMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_FAMILY_GOAL, minutes).apply()
    }

    // Pairing codes are minted by PairingManager (data/local/pairing) — the old
    // 6-digit generator here was never verified by the other device, which is
    // exactly the bug the two-way handshake replaced it for.
}