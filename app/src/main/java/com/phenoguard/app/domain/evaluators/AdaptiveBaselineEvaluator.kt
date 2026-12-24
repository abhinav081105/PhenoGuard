package com.phenoguard.app.domain.evaluators

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PersonalBaselineResult(
    val dayLabel: String,
    val expectedMinutes: Int,
    val todayMinutes: Int,
    val deviationPercent: Int,
    val isUnusuallyHigh: Boolean,
    val message: String
)

/**
 * Adaptive (personalized) baseline module.
 *
 * Learns the user's own behavioural "normal" from their local history instead
 * of using a static 180-minute threshold: it buckets records into weekday vs
 * weekend, computes the mean + standard deviation of screen time for that slot,
 * and flags today only when today exceeds the personal mean by >1 standard
 * deviation. Everything is computed on-device from Room history.
 */
object AdaptiveBaselineEvaluator {

    private const val MIN_HISTORY = 3
    private const val Z_SCORE_TRIGGER = 1.0

    fun evaluate(records: List<UsageRecordEntity>): PersonalBaselineResult? {
        val sorted = records.sortedBy { it.timestamp }
        if (sorted.size < MIN_HISTORY) return null

        val latest = sorted.last()
        val dayCal = Calendar.getInstance().apply { timeInMillis = latest.timestamp }
        val isWeekend = isWeekendDay(dayCal)

        val history = sorted.dropLast(1).filter { record ->
            val cal = Calendar.getInstance().apply { timeInMillis = record.timestamp }
            isWeekendDay(cal) == isWeekend
        }
        if (history.isEmpty()) return null

        val mean = history.map { it.totalScreenTimeMinutes }.average()
        val variance = history
            .map { (it.totalScreenTimeMinutes - mean).let { d -> d * d } }
            .average()
        val stdDev = sqrt(variance)

        val today = latest.totalScreenTimeMinutes
        val z = if (stdDev > 1e-6) (today - mean) / stdDev else 0.0
        val isUnusuallyHigh = z > Z_SCORE_TRIGGER && today > mean
        val deviationPercent = if (mean <= 0) 0 else ((today - mean) / mean * 100).roundToInt()

        val expected = mean.roundToInt()
        val dayLabel = SimpleDateFormat("EEEE", Locale.getDefault()).format(dayCal.time)

        val message = when {
            isUnusuallyHigh -> "Unusually heavy for a $dayLabel. Your typical $dayLabel averages ${expected}m, but today is ${today}m (+$deviationPercent%)."
            today > mean -> "A bit above your usual $dayLabel (${expected}m average) at ${today}m."
            today < mean -> "Lighter than your typical $dayLabel (${expected}m average) at ${today}m."
            else -> "Today matches your usual $dayLabel pattern (~${expected}m)."
        }

        return PersonalBaselineResult(
            dayLabel = dayLabel,
            expectedMinutes = expected,
            todayMinutes = today,
            deviationPercent = deviationPercent,
            isUnusuallyHigh = isUnusuallyHigh,
            message = message
        )
    }

    private fun isWeekendDay(cal: Calendar): Boolean {
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        return dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
    }
}