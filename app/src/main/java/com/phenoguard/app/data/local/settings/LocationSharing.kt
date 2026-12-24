package com.phenoguard.app.data.local.settings

import android.content.Context

/**
 * Child-side consent switch for location sharing.
 *
 * Off by default and only ever turned on from the child's own screen, so the
 * report can honestly say the child opts in (and can revoke it at any time).
 */
object LocationSharing {

    private const val PREFS = "phenoguard_location_sharing"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_SENT = "last_sent"
    private const val KEY_LAST_PROMPT = "last_prompt"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun lastSentAt(context: Context): Long = prefs(context).getLong(KEY_LAST_SENT, 0L)

    fun markSent(context: Context, at: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY_LAST_SENT, at).apply()
    }

    /** True when the OS permission is already granted (so no prompt is needed). */
    fun hasPermission(context: Context): Boolean {
        val fine = android.Manifest.permission.ACCESS_FINE_LOCATION
        val coarse = android.Manifest.permission.ACCESS_COARSE_LOCATION
        return androidx.core.content.ContextCompat.checkSelfPermission(context, fine) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, coarse) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}
