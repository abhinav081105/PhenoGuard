package com.phenoguard.app.domain.model

/**
 * Risk tiers for digital behavioral phenotyping.
 * Tier 0 (HEALTHY): Normal balanced usage, low late-night, stable app focus.
 * Tier 1 (PROBLEMATIC): Moderate concern, elevated late-night or rising app-switching loops.
 * Tier 2 (HIGH_CONCERN): Severe behavioral risk, chronic late-night activity, frantic app switching.
 */
enum class RiskTier(val tierIndex: Int, val displayName: String, val colorHex: Long) {
    HEALTHY(0, "Healthy Wellbeing", 0xFF00E676),
    PROBLEMATIC(1, "Potentially Problematic", 0xFFFFD600),
    HIGH_CONCERN(2, "High Concern", 0xFFFF1744);

    companion object {
        fun fromIndex(index: Int): RiskTier = when (index) {
            0 -> HEALTHY
            1 -> PROBLEMATIC
            2 -> HIGH_CONCERN
            else -> HEALTHY
        }
    }
}
