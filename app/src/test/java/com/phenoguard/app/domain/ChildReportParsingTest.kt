package com.phenoguard.app.domain

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.domain.report.WeeklyReport
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The parent's Child screen turns the child's daily records into a seven-day
 * series. `org.json` is an Android-only class, so parsing itself is covered by
 * the instrumentation behaviour, while the mapping logic is pinned here with
 * plain entities.
 */
class ChildReportParsingTest {

    private fun record(date: String, minutes: Int, risk: Int = 1) = UsageRecordEntity(
        dateString = date,
        timestamp = 1761200000000,
        lateNightRatio = 0.05f,
        appSwitchVelocity = 0.4f,
        sessionRestartFrequency = 0.2f,
        totalScreenTimeMinutes = minutes,
        totalInteractionCount = 120,
        predictedRiskTier = risk,
        riskProbabilityPercent = 54,
        primaryDriverFeature = "Late-Night",
        isBaselineFlagged = false
    )

    @Test
    fun `child records map onto a fixed seven day window`() {
        val records = listOf(
            record("2026-10-21", 121),
            record("2026-10-22", 205, risk = 2),
            record("2026-10-23", 150)
        )
        val points = WeeklyReport.build(records, LocalDate.of(2026, 10, 23))
        assertEquals(7, points.size)
        assertEquals(3, points.count { it.hasRecord })
        assertEquals(205, points.last { it.hasRecord && it.date == "2026-10-22" }.minutes)
        assertEquals("2026-10-23", points.last().date)
    }

    @Test
    fun `missing report days stay empty instead of shifting bars`() {
        val points = WeeklyReport.build(
            listOf(record("2026-10-23", 150)),
            LocalDate.of(2026, 10, 23)
        )
        assertEquals(6, points.count { !it.hasRecord })
        assertEquals(0, points.first().minutes)
    }

    @Test
    fun `days on target uses the limit passed in`() {
        val records = listOf(record("2026-10-21", 121), record("2026-10-22", 90))
        val points = WeeklyReport.build(records, LocalDate.of(2026, 10, 23))
        assertEquals(1, WeeklyReport.daysOnTarget(points, goalMinutes = 120))
        assertEquals(2, WeeklyReport.daysOnTarget(points, goalMinutes = 200))
    }
}
