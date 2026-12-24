package com.phenoguard.app.data.local.settings

import android.content.Context

/**
 * Local, privacy-first storage for user wellbeing preferences.
 * Plain SharedPreferences - zero cloud sync.
 */
object WellbeingSettings {

    private const val PREFS = "phenoguard_wellbeing"
    private const val KEY_DAILY_GOAL = "daily_goal_minutes"
    private const val KEY_FOCUS_MINUTES = "focus_minutes"
    private const val KEY_BEDTIME_MINUTES = "bedtime_minutes"
    private const val KEY_WIND_DOWN_ENABLED = "wind_down_enabled"
    private const val KEY_BEDTIME_ENABLED = "bedtime_lock_enabled"
    private const val KEY_BEDTIME_START = "bedtime_lock_start"
    private const val KEY_BEDTIME_END = "bedtime_lock_end"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun dailyGoalMinutes(context: Context): Int = prefs(context).getInt(KEY_DAILY_GOAL, 180)

    fun setDailyGoalMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_DAILY_GOAL, minutes).apply()
    }

    fun focusDurationMinutes(context: Context): Int = prefs(context).getInt(KEY_FOCUS_MINUTES, 25)

    fun setFocusDurationMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_FOCUS_MINUTES, minutes).apply()
    }

    fun bedtimeMinutes(context: Context): Int = prefs(context).getInt(KEY_BEDTIME_MINUTES, 22 * 60)

    fun setBedtimeMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_BEDTIME_MINUTES, minutes).apply()
    }

    fun windDownEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WIND_DOWN_ENABLED, false)

    fun setWindDownEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WIND_DOWN_ENABLED, enabled).apply()
    }

    // ── Bedtime lock (schedule mode) ─────────────────────────────────────────

    fun bedtimeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BEDTIME_ENABLED, false)

    fun setBedtimeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BEDTIME_ENABLED, enabled).apply()
    }

    fun bedtimeStartMinutes(context: Context): Int =
        prefs(context).getInt(KEY_BEDTIME_START, 22 * 60)

    fun setBedtimeStartMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_BEDTIME_START, minutes.coerceIn(0, 1439)).apply()
    }

    fun bedtimeEndMinutes(context: Context): Int =
        prefs(context).getInt(KEY_BEDTIME_END, 6 * 60)

    fun setBedtimeEndMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_BEDTIME_END, minutes.coerceIn(0, 1439)).apply()
    }

    fun resetAll(context: Context) {
        prefs(context).edit().clear().apply()
    }}