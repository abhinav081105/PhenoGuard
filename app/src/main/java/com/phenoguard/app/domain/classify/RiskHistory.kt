package com.phenoguard.app.domain.classify

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/**
 * Stores one verdict per calendar day so repeated-behaviour rules and the
 * weekly escalation alert can work across app restarts.
 */
object RiskHistory {
    private const val PREFS = "phenoguard_risk_history"
    private const val KEY_DAYS = "days_json"
    private const val KEY_LAST_WEEKLY = "last_weekly_escalation_day"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun days(context: Context): MutableMap<String, String> {
        val raw = prefs(context).getString(KEY_DAYS, null) ?: return mutableMapOf()
        return runCatching {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, String>()
            obj.keys().forEach { map[it] = obj.optString(it) }
            map
        }.getOrDefault(mutableMapOf())
    }

    fun recordToday(context: Context, status: UsageStatus) {
        val map = days(context)
        map[LocalDate.now().toString()] = status.name
        // Keep two weeks – enough for the 3-day and weekly rules.
        val trimmed = JSONObject()
        map.toList().sortedByDescending { it.first }.take(14).forEach { trimmed.put(it.first, it.second) }
        prefs(context).edit().putString(KEY_DAYS, trimmed.toString()).apply()
    }

    fun statusFor(context: Context, date: String): UsageStatus =
        UsageStatus.fromName(days(context)[date])

    /** Consecutive RISKY/NEEDS_ACTION days ending today (or yesterday if today is not yet risky). */
    fun riskyStreakDays(context: Context): Int {
        val map = days(context)
        fun isRisky(day: LocalDate): Boolean {
            val name = map[day.toString()] ?: return false
            val status = UsageStatus.fromName(name)
            return status.rank >= UsageStatus.RISKY.rank
        }
        var day = LocalDate.now()
        if (!isRisky(day)) day = day.minusDays(1)
        var streak = 0
        while (isRisky(day)) {
            streak++
            day = day.minusDays(1)
        }
        return streak
    }

    fun weeklySummary(context: Context, daysCount: Int = 7): List<Pair<String, UsageStatus>> {
        val map = days(context)
        return (0 until daysCount).map { offset ->
            val date = LocalDate.now().minusDays(offset.toLong()).toString()
            date to UsageStatus.fromName(map[date])
        }
    }

    /** The weekly escalation alert is posted at most once per calendar day. */
    fun shouldEscalateWeekly(context: Context, streakDays: Int): Boolean {
        if (streakDays < 3) return false
        val today = LocalDate.now().toString()
        if (prefs(context).getString(KEY_LAST_WEEKLY, null) == today) return false
        prefs(context).edit().putString(KEY_LAST_WEEKLY, today).apply()
        return true
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
