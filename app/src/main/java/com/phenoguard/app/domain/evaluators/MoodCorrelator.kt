package com.phenoguard.app.domain.evaluators

import com.phenoguard.app.data.local.entity.MoodEntryEntity
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import kotlin.math.roundToInt

data class MoodCorrelation(val message: String, val positiveCorrelation: Boolean)

/**
 * Correlates user mood entries with on-device usage metrics.
 * Finds relationships like: "On low-mood days, screen time averaged X min."
 * Non-clinical — purely descriptive of the user's own self-reported patterns.
 */
object MoodCorrelator {

    fun correlate(
        records: List<UsageRecordEntity>,
        moods: List<MoodEntryEntity>
    ): MoodCorrelation? {
        if (moods.size < 3 || records.isEmpty()) return null

        val recByDate = records.associateBy { it.dateString }
        val goodDays = moods.filter { it.moodLevel >= 4 }
            .mapNotNull { recByDate[it.dateString] }
        val badDays = moods.filter { it.moodLevel <= 2 }
            .mapNotNull { recByDate[it.dateString] }

        if (goodDays.isEmpty() || badDays.isEmpty()) {
            return MoodCorrelation(
                message = "Track mood + usage for at least 3 distinct days to see correlations.",
                positiveCorrelation = false
            )
        }

        if (goodDays.isEmpty() || badDays.isEmpty()) {
            return MoodCorrelation(
                message = "Track mood + usage for at least 3 distinct days to see correlations.",
                positiveCorrelation = false
            )
        }
        val avgGood = goodDays.map { it.totalScreenTimeMinutes }.average().takeIf { it.isFinite() }?.roundToInt() ?: 0
        val avgBad = badDays.map { it.totalScreenTimeMinutes }.average().takeIf { it.isFinite() }?.roundToInt() ?: 0
        val avgGoodRisk = goodDays.map { it.riskProbabilityPercent }.average().takeIf { it.isFinite() }?.roundToInt() ?: 0
        val avgBadRisk = badDays.map { it.riskProbabilityPercent }.average().takeIf { it.isFinite() }?.roundToInt() ?: 0

        return if (avgBad > avgGood) {
            MoodCorrelation(
                message = "On low-mood days you average ${avgBad} min screen time vs ${avgGood} min on good days. Average risk ${avgBadRisk}% vs ${avgGoodRisk}%.",
                positiveCorrelation = true
            )
        } else {
            MoodCorrelation(
                message = "Mood and usage don't show a clear link yet. Keep logging daily.",
                positiveCorrelation = false
            )
        }
    }
}