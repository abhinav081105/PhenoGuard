package com.phenoguard.app.admin

import android.content.Context

/**
 * Records attempts to switch protection off (tamper detection).
 *
 * Android gives no way to *prevent* an admin being disabled — a parent-granted
 * Device Admin can always be revoked by the device owner. What a real product
 * can do is notice immediately and make it visible, so the parent learns about
 * it instead of silently losing enforcement. [PhenoGuardAdmin] calls this from
 * `onDisabled`, and the Family screen surfaces the pending alert.
 */
object TamperGuard {

    private const val PREFS = "phenoguard_tamper"
    private const val KEY_DISABLED_AT = "admin_disabled_at"
    private const val KEY_DISABLE_REQUESTED_AT = "disable_requested_at"
    private const val KEY_ACK = "acknowledged_at"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Called from the DeviceAdminReceiver when the admin is actually removed. */
    fun recordAdminDisabled(context: Context) {
        prefs(context).edit()
            .putLong(KEY_DISABLED_AT, System.currentTimeMillis())
            .apply()
    }

    /** Called when someone opens the "deactivate" dialog. */
    fun recordDisableRequested(context: Context) {
        prefs(context).edit()
            .putLong(KEY_DISABLE_REQUESTED_AT, System.currentTimeMillis())
            .apply()
    }

    fun disabledAt(context: Context): Long = prefs(context).getLong(KEY_DISABLED_AT, 0L)

    fun disableRequestedAt(context: Context): Long =
        prefs(context).getLong(KEY_DISABLE_REQUESTED_AT, 0L)

    /** Unacknowledged event the parent has not seen yet. */
    fun hasPendingAlert(context: Context): Boolean {
        val event = maxOf(disabledAt(context), disableRequestedAt(context))
        return event > prefs(context).getLong(KEY_ACK, 0L)
    }

    fun acknowledge(context: Context) {
        prefs(context).edit()
            .putLong(KEY_ACK, System.currentTimeMillis())
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
