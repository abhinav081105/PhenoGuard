package com.phenoguard.app.domain.model

/**
 * Normalized and raw behavioral feature vector extracted from native UsageStatsManager.
 * Zero content inspection: computed strictly from package timestamps and transition events.
 */
data class BehavioralFeatures(
    /** Fraction of daily screen time active between 11:00 PM and 5:00 AM (0.0 to 1.0) */
    val lateNightRatio: Float,

    /** App switching velocity: distinct package switches per 10-minute rolling interval (normalized 0.0 to 1.0) */
    val appSwitchVelocity: Float,

    /** Compulsive session reopen loops: same app backgrounded and reopened within <= 120s (normalized 0.0 to 1.0) */
    val sessionRestartFrequency: Float,

    /** Total daily screen time in minutes (metadata aggregate) */
    val totalScreenTimeMinutes: Int,

    /** Number of distinct app launches/interactions in the 24-hour period */
    val totalInteractionCount: Int,

    /** Timestamp in epoch millis when this vector was extracted */
    val timestamp: Long = System.currentTimeMillis()
) {
    /**
     * Converts to the 3-feature float array expected by the TFLite inference engine.
     * Shape: [1, 3] -> [lateNightRatio, appSwitchVelocity, sessionRestartFrequency]
     */
    fun toTensorInput(): FloatArray {
        return floatArrayOf(
            lateNightRatio.coerceIn(0f, 1f),
            appSwitchVelocity.coerceIn(0f, 1f),
            sessionRestartFrequency.coerceIn(0f, 1f)
        )
    }
}
