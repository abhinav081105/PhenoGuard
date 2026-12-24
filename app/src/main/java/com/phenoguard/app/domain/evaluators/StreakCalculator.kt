package com.phenoguard.app.domain.evaluators

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import java.time.LocalDate

/**
 * Computes consecutive healthy (Tier 0) days, counting back from today.
 * Used to gamify sustained wellbeing: a "healthy streak".
 */
object StreakCalculator {

    fun healthyStreakDays(records: List<UsageRecordEntity>): Int {
        if (records.isEmpty()) return 0
        val byDate = records.associateBy { it.dateString }

        var day = LocalDate.now()
        if (byDate[day.toString()]?.predictedRiskTier != 0) {
            day = day.minusDays(1)
        }

        var streak = 0
        while (byDate[day.toString()]?.predictedRiskTier == 0) {
            streak++
            day = day.minusDays(1)
        }
        return streak
    }
}