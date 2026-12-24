package com.phenoguard.app.domain.report

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One bar of the parent's seven-day report. */
data class DayPoint(
    val date: String,
    val dayLabel: String,
    val minutes: Int,
    val riskPercent: Int,
    val hasRecord: Boolean
)

/**
 * Builds a fixed seven-day series (oldest → today) from the daily Room records.
 *
 * Days without a record are returned as zeroes with [DayPoint.hasRecord] false,
 * so the chart never silently shifts bars when a day is missing — the single
 * most common reporting bug in screen-time apps.
 */
object WeeklyReport {

    fun build(
        records: List<UsageRecordEntity>,
        today: LocalDate = LocalDate.now(),
        days: Int = 7
    ): List<DayPoint> {
        val byDate = records.associateBy { it.dateString }
        val formatter = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
        return (days - 1 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            val key = date.toString()
            val record = byDate[key]
            DayPoint(
                date = key,
                dayLabel = date.format(formatter).take(2),
                minutes = record?.totalScreenTimeMinutes ?: 0,
                riskPercent = record?.riskProbabilityPercent ?: 0,
                hasRecord = record != null
            )
        }
    }

    val List<DayPoint>.averageMinutes: Int
        get() = if (isEmpty()) 0 else sumOf { it.minutes } / size

    val List<DayPoint>.totalMinutes: Int
        get() = sumOf { it.minutes }

    /** Days at or under the goal — the honest "on target" count. */
    fun daysOnTarget(points: List<DayPoint>, goalMinutes: Int): Int =
        points.count { it.hasRecord && it.minutes <= goalMinutes }
}
