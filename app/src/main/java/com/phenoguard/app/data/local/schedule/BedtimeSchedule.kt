package com.phenoguard.app.data.local.schedule

import com.phenoguard.app.data.local.settings.WellbeingSettings
import android.content.Context
import java.util.Calendar

/**
 * Bedtime ("school night") window enforcement.
 *
 * A window such as 21:00 → 07:00 wraps past midnight, so the check has to be
 * written as a wrap-aware interval rather than `now in start..end`. The helper
 * below is pure and unit-testable, which is why it lives outside the service.
 */
object BedtimeSchedule {

    fun isInsideWindow(
        nowMinutes: Int,
        startMinutes: Int,
        endMinutes: Int
    ): Boolean {
        if (startMinutes == endMinutes) return false
        return if (startMinutes < endMinutes) {
            nowMinutes in startMinutes until endMinutes
        } else {
            // Wraps past midnight, e.g. 21:00 → 07:00.
            nowMinutes >= startMinutes || nowMinutes < endMinutes
        }
    }

    fun nowMinutes(context: Context): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    /** True when the device should currently be locked for bedtime. */
    fun isActiveNow(context: Context): Boolean {
        if (!WellbeingSettings.bedtimeEnabled(context)) return false
        return isInsideWindow(
            nowMinutes = nowMinutes(context),
            startMinutes = WellbeingSettings.bedtimeStartMinutes(context),
            endMinutes = WellbeingSettings.bedtimeEndMinutes(context)
        )
    }

    fun describe(startMinutes: Int, endMinutes: Int): String =
        "${formatClock(startMinutes)} – ${formatClock(endMinutes)}"

    /** Stable key for the current nightly window, used to lock only once. */
    fun windowKey(context: Context): String {
        val start = WellbeingSettings.bedtimeStartMinutes(context)
        val now = nowMinutes(context)
        val cal = Calendar.getInstance()
        if (start > WellbeingSettings.bedtimeEndMinutes(context) && now < start) {
            // After midnight: still the window that began yesterday.
            cal.add(Calendar.DAY_OF_MONTH, -1)
        }
        return "%04d-%02d-%02d".format(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    private const val PREFS = "phenoguard_bedtime"
    private const val KEY_LOCKED_WINDOW = "locked_window"

    fun alreadyLocked(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LOCKED_WINDOW, null) == windowKey(context)

    fun markLocked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOCKED_WINDOW, windowKey(context))
            .apply()
    }


    fun formatClock(minutes: Int): String {
        val h = (minutes / 60).coerceIn(0, 23)
        val m = (minutes % 60).coerceIn(0, 59)
        val suffix = if (h < 12) "AM" else "PM"
        val hour12 = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        return "%d:%02d %s".format(hour12, m, suffix)
    }
}
