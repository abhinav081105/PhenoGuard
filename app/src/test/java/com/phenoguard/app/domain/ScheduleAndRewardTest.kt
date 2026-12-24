package com.phenoguard.app.domain

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.data.local.schedule.BedtimeSchedule
import com.phenoguard.app.domain.report.WeeklyReport
import com.phenoguard.app.domain.rewards.RewardEngine
import com.phenoguard.app.domain.rewards.RewardState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the rules that decide what a family sees.
 *
 * These deliberately avoid Android classes so they run in a normal unit-test
 * task: the scheduling window, the rewards maths and the seven-day report are
 * exactly the places where an off-by-one is invisible in a demo but wrong.
 */
class ScheduleAndRewardTest {

    // ── Bedtime window ──────────────────────────────────────────────────────

    @Test
    fun `window that wraps midnight is active late at night`() {
        // 21:00 → 07:00
        assertTrue(BedtimeSchedule.isInsideWindow(22 * 60, 21 * 60, 7 * 60))
        assertTrue(BedtimeSchedule.isInsideWindow(2 * 60, 21 * 60, 7 * 60))
    }

    @Test
    fun `window that wraps midnight is inactive during the day`() {
        assertFalse(BedtimeSchedule.isInsideWindow(12 * 60, 21 * 60, 7 * 60))
        assertFalse(BedtimeSchedule.isInsideWindow(19 * 60 + 59, 21 * 60, 7 * 60))
    }

    @Test
    fun `window with equal ends is never active`() {
        assertFalse(BedtimeSchedule.isInsideWindow(22 * 60, 9 * 60, 9 * 60))
    }

    @Test
    fun `clock formatting is twelve hour`() {
        assertEquals("9:00 PM", BedtimeSchedule.formatClock(21 * 60))
        assertEquals("7:00 AM", BedtimeSchedule.formatClock(7 * 60))
        assertEquals("12:00 AM", BedtimeSchedule.formatClock(0))
    }

    // ── Rewards ─────────────────────────────────────────────────────────────

    private fun record(date: String, minutes: Int, tier: Int = 0) = UsageRecordEntity(
        dateString = date,
        timestamp = 0L,
        lateNightRatio = 0f,
        appSwitchVelocity = 0f,
        sessionRestartFrequency = 0f,
        totalScreenTimeMinutes = minutes,
        totalInteractionCount = 0,
        predictedRiskTier = tier,
        riskProbabilityPercent = 0,
        primaryDriverFeature = "Balanced",
        isBaselineFlagged = false
    )

    @Test
    fun `no records means no points and level one`() {
        val state = RewardEngine.compute(emptyList(), goalMinutes = 120, streakDays = 0)
        assertEquals(0, state.points)
        assertEquals(1, state.level)
    }

    @Test
    fun `days under goal earn twenty points each`() {
        val records = (1..5).map { record("2026-10-0$it", minutes = 60) }
        val state = RewardEngine.compute(records, goalMinutes = 120, streakDays = 0)
        assertEquals(100, state.points)
        assertEquals(1, state.level)
        assertTrue(state.levelProgress > 0.8f)
    }

    @Test
    fun `level rises every hundred and twenty points`() {
        val records = (1..6).map { record("2026-10-0$it", minutes = 60) }
        val state = RewardEngine.compute(records, goalMinutes = 120, streakDays = 0)
        assertEquals(120, state.points)
        assertEquals(2, state.level)
        assertEquals(0f, state.levelProgress, 0.001f)
    }

    @Test
    fun `going far over the goal never removes points`() {
        val records = listOf(record("2026-10-01", minutes = 600))
        val state = RewardEngine.compute(records, goalMinutes = 60, streakDays = 0)
        assertEquals(0, state.points)
        assertTrue(state.points >= 0)
    }

    @Test
    fun `streak days add a bonus`() {
        val records = listOf(record("2026-10-01", minutes = 60))
        val state = RewardEngine.compute(records, goalMinutes = 120, streakDays = 4)
        assertEquals(20 + 4 * 5, state.points)
        assertEquals(4, state.streakDays)
    }

    @Test
    fun `goal fraction is clamped`() {
        assertEquals(0f, RewardEngine.goalFraction(0, 0), 0.001f)
        assertEquals(1f, RewardEngine.goalFraction(500, 100), 0.001f)
        assertEquals(0.5f, RewardEngine.goalFraction(30, 60), 0.001f)
    }

    // ── Weekly report ───────────────────────────────────────────────────────

    @Test
    fun `seven day report always returns seven points oldest first`() {
        val today = LocalDate.of(2026, 10, 22)
        val points = WeeklyReport.build(
            records = listOf(
                record("2026-10-22", 100),
                record("2026-10-20", 200)
            ),
            today = today
        )
        assertEquals(7, points.size)
        assertEquals("2026-10-16", points.first().date)
        assertEquals("2026-10-22", points.last().date)
    }

    @Test
    fun `missing days stay in place and are marked empty`() {
        val today = LocalDate.of(2026, 10, 22)
        val points = WeeklyReport.build(listOf(record("2026-10-22", 100)), today)
        val empty = points.filterNot { it.hasRecord }
        assertEquals(6, empty.size)
        assertEquals(0, empty.first().minutes)
    }

    @Test
    fun `days on target counts only recorded days`() {
        val today = LocalDate.of(2026, 10, 22)
        val points = WeeklyReport.build(
            records = listOf(
                record("2026-10-22", 90),
                record("2026-10-21", 130),
                record("2026-10-20", 60)
            ),
            today = today
        )
        assertEquals(2, WeeklyReport.daysOnTarget(points, goalMinutes = 120))
        assertEquals(280, points.sumOf { it.minutes })
    }

    @Test
    fun `reward state default is level one`() {
        assertEquals(1, RewardState().level)
        assertEquals(RewardState.POINTS_PER_LEVEL, RewardState().pointsToNextLevel)
    }
}
