package com.phenoguard.app.domain.model

/**
 * Non-clinical, actionable wellbeing recommendation mapped to the primary XAI driving factor.
 * Emphasizes healthy boundaries and habit adjustments without medical terminology.
 */
data class Nudge(
    val title: String,
    val recommendation: String,
    val actionableStep: String,
    val category: NudgeCategory
)

enum class NudgeCategory {
    SLEEP_HYGIENE,
    FOCUS_PROTECTION,
    COMPULSIVE_HABIT_REDUCTION,
    GENERAL_MAINTENANCE
}
