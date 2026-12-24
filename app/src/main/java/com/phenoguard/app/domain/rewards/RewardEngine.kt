package com.phenoguard.app.domain.rewards

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.domain.evaluators.StreakCalculator
import kotlin.math.max

/**
 * Real rewards model behind the child "level" and "streak" cards.
 *
 * Points are earned from *behaviour the child controls*, never from risk
 * scoring, so the child is rewarded for steady habits rather than punished for
 * a bad day:
 *
 *  - a day at or under the daily goal ............. +20
 *  - a day up to 25% over the goal ................ +5
 *  - a day far over the goal ...................... 0 (no penalty)
 *  - each day of the current healthy streak ....... +5 bonus
 *
 * Level thresholds are 120 points, so a child sees a level-up roughly every
 * week of good habits. All maths is deterministic and unit-testable.
 */
data class RewardState(
    val points: Int = 0,
    val level: Int = 1,
    val levelProgress: Float = 0f,
    val pointsToNextLevel: Int = POINTS_PER_LEVEL,
    val streakDays: Int = 0
) {
    companion object {
        const val POINTS_PER_LEVEL = 120
    }
}

object RewardEngine {

    /** Number of days of history that count towards the current total. */
    private const val WINDOW_DAYS = 30

    fun compute(
        records: List<UsageRecordEntity>,
        goalMinutes: Int,
        streakDays: Int = StreakCalculator.healthyStreakDays(records)
    ): RewardState {
        if (records.isEmpty()) return RewardState()
        val goal = goalMinutes.coerceAtLeast(1)
        val window = records.sortedByDescending { it.timestamp }.take(WINDOW_DAYS)

        var points = 0
        window.forEach { record ->
            val minutes = record.totalScreenTimeMinutes
            points += when {
                minutes <= goal -> 20
                minutes <= (goal * 1.25f).toInt() -> 5
                else -> 0
            }
        }
        points += streakDays * 5
        points = max(0, points)

        val level = points / RewardState.POINTS_PER_LEVEL + 1
        val intoLevel = points % RewardState.POINTS_PER_LEVEL
        return RewardState(
            points = points,
            level = level,
            levelProgress = intoLevel / RewardState.POINTS_PER_LEVEL.toFloat(),
            pointsToNextLevel = RewardState.POINTS_PER_LEVEL - intoLevel,
            streakDays = streakDays
        )
    }

    /** Share of today's allowance already used, clamped to 0..1. */
    fun goalFraction(usedMinutes: Int, limitMinutes: Int): Float =
        if (limitMinutes <= 0) 0f
        else (usedMinutes.toFloat() / limitMinutes).coerceIn(0f, 1f)

    /** Friendly, non-punitive copy for the last 15 minutes of a session. */
    fun timeMessage(remainingMinutes: Int): String = when {
        remainingMinutes <= 0 -> "Time is up for today. Nice work — see you tomorrow."
        remainingMinutes <= 5 -> "Five minutes left. Good moment to finish up."
        remainingMinutes <= 15 -> "Fifteen minutes left. Wrap up whatever you are doing."
        remainingMinutes <= 45 -> "Steady pace. You are doing well."
        else -> "Plenty of time. Enjoy it."
    }
}
