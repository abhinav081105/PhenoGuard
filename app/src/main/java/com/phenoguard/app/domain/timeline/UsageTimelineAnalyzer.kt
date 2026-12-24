package com.phenoguard.app.domain.timeline

import android.app.usage.UsageEvents
import com.phenoguard.app.data.collector.UsageStatsHelper.RawUsageEvent
import com.phenoguard.app.domain.risk.AppRiskClassifier
import java.util.Calendar

enum class TimelineFlag(val label: String) {
    LATE_NIGHT("Late-night usage"),
    SPIKE("Usage spike"),
    RAPID_SWITCHING("Rapid app switching"),
    HIGH_RISK_APP("High-risk app")
}

data class TimelineSlot(
    val slotStart: Long,
    val activeMinutes: Int,
    val distinctPackages: Int,
    val flags: List<TimelineFlag>,
    val topPackage: String = "",
    val topAppLabel: String = "",
    val riskLevel: Int = 0
)

/**
 * Breaks raw usage events into fixed slots and flags moments of concern:
 * late-night activity, usage spikes, frantic app-switching bursts and slots
 * dominated by a high-risk app.
 */
object UsageTimelineAnalyzer {

    const val SLOT_MILLIS = 15 * 60 * 1000L
    private const val SPIKE_MINUTES = 30
    private const val RAPID_SWITCH_THRESHOLD = 6

    /** Trailing window, used by the on-device timeline. */
    fun build(
        slotsCount: Int = 96,
        now: Long = System.currentTimeMillis(),
        events: List<RawUsageEvent>,
        labeler: (String) -> String = { it }
    ): List<TimelineSlot> =
        buildWindow(now - slotsCount * SLOT_MILLIS, slotsCount, now, events, labeler)

    /** Today's slots (local midnight until [now]). */
    fun buildToday(
        now: Long = System.currentTimeMillis(),
        events: List<RawUsageEvent>,
        labeler: (String) -> String = { it }
    ): List<TimelineSlot> {
        val start = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val slots = (((now - start) / SLOT_MILLIS).toInt() + 1).coerceIn(1, 96)
        return buildWindow(start, slots, now, events, labeler)
    }

    fun buildWindow(
        windowStart: Long,
        slotsCount: Int,
        now: Long,
        events: List<RawUsageEvent>,
        labeler: (String) -> String = { it }
    ): List<TimelineSlot> {
        val activeMillis = LongArray(slotsCount)
        val packageMillis = Array(slotsCount) { mutableMapOf<String, Long>() }

        val sorted = events.sortedBy { it.timestamp }
        for (i in 0 until sorted.size - 1) {
            val current = sorted[i]
            if (!isForegroundEvent(current.eventType)) continue
            val next = sorted[i + 1]
            val start = maxOf(current.timestamp, windowStart)
            val end = minOf(next.timestamp, now)
            if (end <= start) continue

            val duration = (end - start).coerceIn(0L, 30 * 60 * 1000L)
            val index = ((current.timestamp - windowStart) / SLOT_MILLIS).toInt()
            if (index in 0 until slotsCount) {
                activeMillis[index] += duration
                val pkg = current.packageName
                packageMillis[index][pkg] = (packageMillis[index][pkg] ?: 0L) + duration
            }
        }

        val calendar = Calendar.getInstance()
        return (0 until slotsCount).mapNotNull { index ->
            val activeMin = (activeMillis[index] / 60000L).toInt()
            if (activeMin <= 0) return@mapNotNull null

            val slotStart = windowStart + index * SLOT_MILLIS
            calendar.timeInMillis = slotStart
            val hour = calendar.get(Calendar.HOUR_OF_DAY)
            val perPackage = packageMillis[index]
            val top = perPackage.maxByOrNull { it.value }

            val topPkg = top?.key ?: ""
            val topLabel = if (topPkg.isEmpty()) "" else labeler(topPkg)
            val nightMinutes = if (hour >= 22 || hour < 6) activeMin else 0
            val risk = if (topPkg.isEmpty()) null else AppRiskClassifier.assess(
                packageName = topPkg,
                label = topLabel,
                minutes = (top?.value ?: 0L).let { (it / 60000L).toInt() },
                nightMinutes = nightMinutes
            )

            val flags = buildList {
                if (nightMinutes > 0) add(TimelineFlag.LATE_NIGHT)
                if (activeMin >= SPIKE_MINUTES) add(TimelineFlag.SPIKE)
                if (perPackage.size >= RAPID_SWITCH_THRESHOLD) add(TimelineFlag.RAPID_SWITCHING)
                if (risk != null && risk.level.rank >= 2) add(TimelineFlag.HIGH_RISK_APP)
            }

            TimelineSlot(
                slotStart = slotStart,
                activeMinutes = activeMin,
                distinctPackages = perPackage.size,
                flags = flags,
                topPackage = topPkg,
                topAppLabel = topLabel,
                riskLevel = risk?.level?.rank ?: 0
            )
        }
    }

    private fun isForegroundEvent(type: Int): Boolean =
        type == UsageEvents.Event.ACTIVITY_RESUMED || type == UsageEvents.Event.MOVE_TO_FOREGROUND
}
