package com.phenoguard.app.domain.classify

import com.phenoguard.app.domain.risk.AppCategory
import com.phenoguard.app.domain.risk.AppRisk

/**
 * The four parent-facing verdicts required by the project scope.
 * This is deliberately separate from the historical ML `RiskTier`, which is
 * still used by the on-device behavioural charts.
 */
enum class UsageStatus(val label: String, val rank: Int, val colorHex: Long) {
    HEALTHY("Healthy", 0, 0xFF00E676),
    GOOD("Good", 1, 0xFFFFD600),
    RISKY("Risky", 2, 0xFFFF9100),
    NEEDS_ACTION("Needs Action", 3, 0xFFFF1744);

    companion object {
        fun fromName(name: String?): UsageStatus =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: HEALTHY
    }
}

data class UsageClassification(
    val status: UsageStatus,
    val score: Int,
    val reasons: List<String>,
    val totalMinutes: Int,
    val nightMinutes: Int,
    val midnightMinutes: Int,
    val riskyDays: Int
) {
    /** One short line for the notification and the dashboard badge. */
    val summary: String get() = reasons.take(2).joinToString(" · ")
}

/**
 * Rule-based, multi-factor classification engine.
 *
 * Inputs are exactly the factors in the scope: duration, app category,
 * time-of-day, launch frequency, the parent's restricted list and repeated
 * behaviour across days. No content inside any app is ever inspected.
 */
object UsageClassifier {

    /** The scope's night window: 22:00 → 06:00. */
    const val NIGHT_START_MINUTES = 22 * 60
    const val NIGHT_END_MINUTES = 6 * 60

    private val HEAVY_CATEGORIES = setOf(
        AppCategory.SOCIAL, AppCategory.SHORT_VIDEO, AppCategory.GAMING,
        AppCategory.DATING, AppCategory.ADULT
    )

    fun classify(
        totalMinutes: Int,
        nightMinutes: Int = 0,
        risks: List<AppRisk> = emptyList(),
        restrictedPackages: Set<String> = emptySet(),
        riskyDays: Int = 0,
        midnightMinutes: Int = 0,
        launchCounts: Map<String, Int> = emptyMap()
    ): UsageClassification {
        val reasons = mutableListOf<String>()
        val restrictedUsed = risks.filter { it.packageName in restrictedPackages }
        val heavy = risks.filter { it.category in HEAVY_CATEGORIES }
        val heavyMinutes = heavy.sumOf { it.minutes }
        val launches = heavy.sumOf { launchCounts[it.packageName] ?: it.launches }
        val distinctCategories = risks.map { it.category }.distinct().size

        var score = 0
        if (totalMinutes >= 120) score += 1
        if (totalMinutes >= 210) score += 2
        if (totalMinutes > 300) score += 2
        if (nightMinutes >= 15) score += 2
        if (nightMinutes >= 60) score += 1
        if (midnightMinutes >= 15) score += 2
        if (heavyMinutes >= 45) score += 1
        if (heavyMinutes >= 90) score += 2
        if (launches >= 20) score += 1
        if (distinctCategories >= 3) score -= 1
        if (risks.any { it.category == AppCategory.EDUCATION }) score -= 1

        val status = when {
            restrictedUsed.isNotEmpty() -> {
                reasons += "Restricted app opened: ${restrictedUsed.first().label}"
                UsageStatus.NEEDS_ACTION
            }

            totalMinutes > 300 -> {
                reasons += "Over 5 hours of screen time today ($totalMinutes min)"
                UsageStatus.NEEDS_ACTION
            }

            midnightMinutes >= 15 -> {
                reasons += "Phone used after midnight ($midnightMinutes min)"
                UsageStatus.NEEDS_ACTION
            }

            riskyDays >= 3 -> {
                reasons += "$riskyDays consecutive risky days"
                UsageStatus.NEEDS_ACTION
            }

            risks.any { it.category == AppCategory.ADULT } -> {
                reasons += "Adult-content app detected"
                UsageStatus.NEEDS_ACTION
            }

            totalMinutes >= 210 -> {
                reasons += "3.5-5 hours of screen time today ($totalMinutes min)"
                UsageStatus.RISKY
            }

            nightMinutes >= 30 -> {
                reasons += "Late-night use ($nightMinutes min, 22:00-06:00)"
                UsageStatus.RISKY
            }

            heavyMinutes >= 90 -> {
                reasons += "Heavy gaming/social use ($heavyMinutes min)"
                UsageStatus.RISKY
            }

            launches >= 20 -> {
                reasons += "Frequent app switching ($launches launches)"
                UsageStatus.RISKY
            }

            riskyDays in 1..2 -> {
                reasons += "Risky usage on $riskyDays previous day(s)"
                UsageStatus.RISKY
            }

            totalMinutes >= 120 -> {
                reasons += "Balanced use ($totalMinutes min, $distinctCategories app types)"
                UsageStatus.GOOD
            }

            nightMinutes > 0 -> {
                reasons += "Some after-hours use ($nightMinutes min)"
                UsageStatus.GOOD
            }

            else -> {
                reasons += "Under 2 hours with no night use"
                UsageStatus.HEALTHY
            }
        }

        if (status == UsageStatus.HEALTHY && risks.any { it.category == AppCategory.EDUCATION }) {
            reasons += "Mostly learning apps"
        }
        if (status != UsageStatus.HEALTHY && totalMinutes in 120..210 && status != UsageStatus.GOOD) {
            reasons += "Daily total $totalMinutes min"
        }
        if (risks.isEmpty() && totalMinutes == 0) reasons += "No usage recorded yet"

        return UsageClassification(
            status = status,
            score = score.coerceIn(0, 100),
            reasons = reasons.distinct(),
            totalMinutes = totalMinutes,
            nightMinutes = nightMinutes,
            midnightMinutes = midnightMinutes,
            riskyDays = riskyDays
        )
    }
}
