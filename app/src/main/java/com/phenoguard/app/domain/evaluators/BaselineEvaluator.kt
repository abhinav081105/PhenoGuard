package com.phenoguard.app.domain.evaluators

import com.phenoguard.app.domain.model.BehavioralFeatures

/**
 * Objective 4: Rule-Based Baseline Module
 * Mimics native Android Digital Wellbeing / iOS Screen Time thresholds:
 * "IF total_screen_time > 180 min (3 hrs) THEN Flag Risk".
 *
 * This serves as the benchmark against which our on-device ML behavioral model is compared.
 */
object BaselineEvaluator {

    private const val SCREEN_TIME_THRESHOLD_MINUTES = 180 // 3 hours

    /**
     * Evaluates whether usage triggers the naive rule-based screen time limit.
     */
    fun evaluate(features: BehavioralFeatures): Boolean {
        return features.totalScreenTimeMinutes > SCREEN_TIME_THRESHOLD_MINUTES
    }

    /**
     * Explanation of why the baseline flagged or did not flag.
     */
    fun getExplanation(features: BehavioralFeatures): String {
        return if (features.totalScreenTimeMinutes > SCREEN_TIME_THRESHOLD_MINUTES) {
            "Baseline Rule Flagged: Total daily screen time (${features.totalScreenTimeMinutes}m) exceeded static 180-minute threshold."
        } else {
            "Baseline Rule Pass: Total daily screen time (${features.totalScreenTimeMinutes}m) is below static 180-minute threshold."
        }
    }
}
