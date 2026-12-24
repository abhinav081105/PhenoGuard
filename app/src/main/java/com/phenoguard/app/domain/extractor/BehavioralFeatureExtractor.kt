package com.phenoguard.app.domain.extractor

import android.app.usage.UsageEvents
import com.phenoguard.app.data.collector.UsageStatsHelper.RawUsageEvent
import com.phenoguard.app.domain.model.BehavioralFeatures
import java.util.Calendar

/**
 * Mathematical Feature Extraction Engine.
 * Converts raw timestamps and foreground/background transition events into high-level behavioral vectors.
 */
object BehavioralFeatureExtractor {

    private const val ROLLING_WINDOW_MILLIS = 10 * 60 * 1000L // 10 minutes
    private const val COMPULSIVE_RESTART_THRESHOLD_MILLIS = 120 * 1000L // 120 seconds

    /**
     * Extracts digital phenotyping features from raw usage events over a given 24-hour window.
     */
    fun extractFeatures(
        events: List<RawUsageEvent>,
        totalScreenTimeMinutes: Int,
        targetDateTimestamp: Long = System.currentTimeMillis()
    ): BehavioralFeatures {
        if (events.isEmpty()) {
            return BehavioralFeatures(
                lateNightRatio = 0f,
                appSwitchVelocity = 0f,
                sessionRestartFrequency = 0f,
                totalScreenTimeMinutes = totalScreenTimeMinutes,
                totalInteractionCount = 0,
                timestamp = targetDateTimestamp
            )
        }

        val sortedEvents = events.sortedBy { it.timestamp }

        val lateNightRatio = computeLateNightRatio(sortedEvents)
        val appSwitchVelocity = computeAppSwitchVelocity(sortedEvents)
        val sessionRestartFreq = computeSessionRestartFrequency(sortedEvents)

        return BehavioralFeatures(
            lateNightRatio = lateNightRatio,
            appSwitchVelocity = appSwitchVelocity,
            sessionRestartFrequency = sessionRestartFreq,
            totalScreenTimeMinutes = totalScreenTimeMinutes,
            totalInteractionCount = sortedEvents.size,
            timestamp = targetDateTimestamp
        )
    }

    /**
     * Objective 2.1: Late-Night Usage Ratio
     * Measures fraction of active device usage inside the scope's night window,
     * 10:00 PM (22:00) to 6:00 AM (06:00).
     */
    fun computeLateNightRatio(sortedEvents: List<RawUsageEvent>): Float {
        var totalActiveMillis = 0L
        var lateNightActiveMillis = 0L

        var currentForegroundStart: Long? = null
        val calendar = Calendar.getInstance()

        for (i in 0 until sortedEvents.size - 1) {
            val current = sortedEvents[i]
            val next = sortedEvents[i + 1]

            // If an app was resumed or moved to foreground
            if (isForegroundEvent(current.eventType)) {
                val duration = (next.timestamp - current.timestamp).coerceIn(0L, 30 * 60 * 1000L)
                totalActiveMillis += duration

                calendar.timeInMillis = current.timestamp
                val hour = calendar.get(Calendar.HOUR_OF_DAY)
                // Night window defined as 22:00 (10 PM) to 06:00 (6 AM)
                if (hour >= 22 || hour < 6) {
                    lateNightActiveMillis += duration
                }
            }
        }

        if (totalActiveMillis <= 0L) return 0f
        return (lateNightActiveMillis.toFloat() / totalActiveMillis.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Objective 2.2: App Switching Velocity
     * Counts distinct package switches in sliding 10-minute windows.
     * Normalized: 0 switches -> 0.0, 40+ switches per 10 min -> 1.0.
     */
    fun computeAppSwitchVelocity(sortedEvents: List<RawUsageEvent>): Float {
        if (sortedEvents.size < 2) return 0f

        val foregroundEvents = sortedEvents.filter { isForegroundEvent(it.eventType) }
        if (foregroundEvents.size < 2) return 0f

        var maxSwitchesInWindow = 0
        var windowStart = 0

        for (windowEnd in foregroundEvents.indices) {
            val endTime = foregroundEvents[windowEnd].timestamp
            while (endTime - foregroundEvents[windowStart].timestamp > ROLLING_WINDOW_MILLIS) {
                windowStart++
            }

            // Count distinct package transitions in [windowStart .. windowEnd]
            var switches = 0
            for (k in windowStart until windowEnd) {
                if (foregroundEvents[k].packageName != foregroundEvents[k + 1].packageName) {
                    switches++
                }
            }
            if (switches > maxSwitchesInWindow) {
                maxSwitchesInWindow = switches
            }
        }

        // Normalize: 40 switches in 10 minutes is an extreme peak (1.0)
        return (maxSwitchesInWindow.toFloat() / 40f).coerceIn(0f, 1f)
    }

    /**
     * Objective 2.3: Session Restart Loops
     * Detects instances where the SAME package was backgrounded and reopened within <= 120 seconds.
     * Normalized: 0 loops -> 0.0, 20+ loops/day -> 1.0.
     */
    fun computeSessionRestartFrequency(sortedEvents: List<RawUsageEvent>): Float {
        val lastBackgroundTime = mutableMapOf<String, Long>()
        var restartLoopCount = 0

        for (event in sortedEvents) {
            val pkg = event.packageName
            val time = event.timestamp

            if (isBackgroundEvent(event.eventType)) {
                lastBackgroundTime[pkg] = time
            } else if (isForegroundEvent(event.eventType)) {
                val bgTime = lastBackgroundTime[pkg]
                if (bgTime != null) {
                    val delta = time - bgTime
                    if (delta in 1..COMPULSIVE_RESTART_THRESHOLD_MILLIS) {
                        restartLoopCount++
                    }
                }
            }
        }

        // Normalize: 20 compulsive restart loops in a day is an extreme flag (1.0)
        return (restartLoopCount.toFloat() / 20f).coerceIn(0f, 1f)
    }

    private fun isForegroundEvent(type: Int): Boolean {
        return type == UsageEvents.Event.ACTIVITY_RESUMED || type == UsageEvents.Event.MOVE_TO_FOREGROUND
    }

    private fun isBackgroundEvent(type: Int): Boolean {
        return type == UsageEvents.Event.ACTIVITY_PAUSED || type == UsageEvents.Event.MOVE_TO_BACKGROUND
    }
}
