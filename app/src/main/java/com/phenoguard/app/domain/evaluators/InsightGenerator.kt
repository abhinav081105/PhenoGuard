package com.phenoguard.app.domain.evaluators

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

data class InsightCard(
    val title: String,
    val body: String
)

/**
 * Auto-generates "Did you know?" insight cards from the user's own local data.
 * Fully offline — pure pattern analysis on the Room record history.
 */
object InsightGenerator {

    fun generate(
        recentRecords: List<UsageRecordEntity>,
        topAppName: String?
    ): List<InsightCard> {
        if (recentRecords.isEmpty()) return emptyList()
        val sortedAsc = recentRecords.sortedBy { it.timestamp }
        val insights = mutableListOf<InsightCard>()

        if (sortedAsc.size >= 7) {
            val thisWeek = sortedAsc.takeLast(7)
            val prevWeek = sortedAsc.dropLast(7).takeLast(7)
            val avgNow = thisWeek.map { it.totalScreenTimeMinutes }.average().takeIf { it.isFinite() }?.roundToInt() ?: 0
            if (prevWeek.isNotEmpty()) {
                val avgPrev = prevWeek.map { it.totalScreenTimeMinutes }.average().takeIf { it.isFinite() }?.roundToInt() ?: 0
                if (avgPrev == 0) {
                    // skip
                } else {
                    val diff = ((avgNow - avgPrev).toFloat() / avgPrev * 100).roundToInt()
                    if (diff > 10) {
                        insights += InsightCard(
                            title = "Screen time trending up",
                            body = "This week you averaged $avgNow min/day, up ${diff}% from last week's $avgPrev min/day."
                        )
                    } else if (diff < -10) {
                        insights += InsightCard(
                            title = "Screen time trending down",
                            body = "This week you averaged $avgNow min/day, down ${-diff}% from last week's $avgPrev min/day. Nice."
                        )
                    }
                }
            }
        }

        if (topAppName != null) {
            insights += InsightCard(
                title = "Most used app",
                body = "$topAppName is your most used app right now."
            )
        }

        val peakDay = peakUsageDay(sortedAsc)
        if (peakDay != null) {
            insights += InsightCard(
                title = "Heaviest usage day",
                body = "$peakDay averages higher screen time than other days in your recent history."
            )
        }

        val lateAvg = sortedAsc.map { it.lateNightRatio }.average().toFloat()
        if (lateAvg > 0.2f) {
            insights += InsightCard(
                title = "Late-night activity",
                body = "You spend ~${(lateAvg * 100).toInt()}% of your screen time between 11 PM and 5 AM."
            )
        }

        return insights.take(4)
    }

    private fun peakUsageDay(records: List<UsageRecordEntity>): String? {
        if (records.size < 5) return null
        val dayTotals = mutableMapOf<Int, MutableList<Int>>()
        val cal = Calendar.getInstance()
        for (r in records) {
            cal.timeInMillis = r.timestamp
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            dayTotals.getOrPut(dow) { mutableListOf() }.add(r.totalScreenTimeMinutes)
        }
        val peak = dayTotals.maxByOrNull { entries -> entries.value.average().takeIf { it.isFinite() } ?: -1.0 } ?: return null
        val peakValues = peak.value
        if (peakValues.isEmpty()) return null
        val dayName = SimpleDateFormat("EEEE", Locale.getDefault()).format(
            Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, peak.key) }.time
        )
        val avg = peakValues.average().takeIf { it.isFinite() }?.roundToInt() ?: 0
        return "$dayName (avg $avg min)"
    }
}