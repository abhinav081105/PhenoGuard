package com.phenoguard.app.domain.evaluators

import com.phenoguard.app.domain.model.BehavioralFeatures
import com.phenoguard.app.domain.model.Nudge
import com.phenoguard.app.domain.model.NudgeCategory
import com.phenoguard.app.domain.model.RiskTier

/**
 * Strategic Add-on 4: Non-Clinical Actionable "Nudge" System.
 * Translates behavioral risk factors into friendly, practical wellbeing recommendations.
 * Strictly non-diagnostic and non-clinical.
 */
object NudgeRecommender {

    fun generateNudge(
        features: BehavioralFeatures,
        riskTier: RiskTier,
        primaryDriver: String
    ): Nudge {
        if (riskTier == RiskTier.HEALTHY) {
            return Nudge(
                title = "Balanced Digital Routine",
                recommendation = "Usage patterns reflect stable focus and restorative sleep windows.",
                actionableStep = "Maintain your current routine. Consider scheduling a tech-free walk today.",
                category = NudgeCategory.GENERAL_MAINTENANCE
            )
        }

        return when {
            primaryDriver.contains("Late-Night", ignoreCase = true) || features.lateNightRatio > 0.30f -> {
                val percent = (features.lateNightRatio * 100).toInt()
                Nudge(
                    title = "Protect Your Sleep Window",
                    recommendation = "$percent% of daily screen time occurred between 11 PM and 5 AM. Late-night blue light suppresses melatonin release.",
                    actionableStep = "Set a device-free wind-down period 30 minutes before bedtime or enable Android Bedtime Mode.",
                    category = NudgeCategory.SLEEP_HYGIENE
                )
            }
            primaryDriver.contains("Switch", ignoreCase = true) || features.appSwitchVelocity > 0.40f -> {
                Nudge(
                    title = "Reduce Rapid App Switching",
                    recommendation = "Elevated switching velocity indicates frequent attentional fragmentation and digital task switching.",
                    actionableStep = "Activate Android Focus Mode or hide distracting notifications during study and work blocks.",
                    category = NudgeCategory.FOCUS_PROTECTION
                )
            }
            primaryDriver.contains("Restart", ignoreCase = true) || features.sessionRestartFrequency > 0.35f -> {
                Nudge(
                    title = "Break Compulsive App Loops",
                    recommendation = "Repeatedly closing and reopening the same app within 2 minutes suggests automatic habit checking.",
                    actionableStep = "Move tempting apps off your home screen or configure a 15-minute notification summary batch.",
                    category = NudgeCategory.COMPULSIVE_HABIT_REDUCTION
                )
            }
            else -> {
                Nudge(
                    title = "Encourage Intentional Screen Time",
                    recommendation = "Overall behavioral intensity is elevated relative to healthy baseline patterns.",
                    actionableStep = "Take a short 10-minute offline breather and set clear intentions before opening your next app.",
                    category = NudgeCategory.GENERAL_MAINTENANCE
                )
            }
        }
    }
}
