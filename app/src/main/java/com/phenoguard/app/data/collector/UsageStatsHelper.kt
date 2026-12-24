package com.phenoguard.app.data.collector

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings

/**
 * Privacy-Preserving System Event Collector.
 * Fetches only native event timestamps and package names via Android's official UsageStatsManager.
 * Zero content access: no accessibility scraping, no text reading, zero permissions beyond usage stats.
 */
class UsageStatsHelper(private val context: Context) {

    private val usageStatsManager =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    /**
     * How far before a window we look for a session that is still open at the
     * window start. Without it, "today" loses the tail of a midnight-crossing
     * session; with it, the interval is simply clipped to the window.
     */
    private val LOOK_BACK_MILLIS = 6 * 60 * 60 * 1000L

    /**
     * Checks whether the user/parent has granted Usage Access permission in Android Settings.
     */
    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Creates an Intent to direct the user directly to the Android Usage Access Settings screen.
     */
    fun createSettingsIntent(): Intent {
        return Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }

    /**
     * Internal representation of a raw transition event.
     */
    data class RawUsageEvent(
        val packageName: String,
        val timestamp: Long,
        val eventType: Int // ACTIVITY_RESUMED / ACTIVITY_PAUSED / MOVE_TO_FOREGROUND / MOVE_TO_BACKGROUND
    )

    /**
     * Queries native system usage events between startTime and endTime.
     */
    fun queryRawEvents(startTime: Long, endTime: Long): List<RawUsageEvent> {
        val eventsList = mutableListOf<RawUsageEvent>()
        val manager = usageStatsManager ?: return eventsList

        try {
            val usageEvents = manager.queryEvents(startTime, endTime)
            val event = UsageEvents.Event()

            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                val type = event.eventType
                // Filter for foreground/background transitions
                if (type == UsageEvents.Event.ACTIVITY_RESUMED ||
                    type == UsageEvents.Event.ACTIVITY_PAUSED ||
                    type == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    type == UsageEvents.Event.MOVE_TO_BACKGROUND
                ) {
                    val pkg = event.packageName ?: ""
                    if (!isExcluded(pkg)) {
                        eventsList.add(
                            RawUsageEvent(
                                packageName = pkg,
                                timestamp = event.timeStamp,
                                eventType = type
                            )
                        )
                    }
                }
            }
        } catch (e: SecurityException) {
            // Permission revoked or not granted
        }

        return eventsList
    }

    /**
     * Screen time for an exact [startTime]..[endTime] window.
     *
     * `queryUsageStats(INTERVAL_DAILY, …)` returns whole-day buckets, so it
     * over-reports any window that is not a full day (for example "since
     * midnight" or "the last 24 hours"). Foreground sessions are therefore
     * reconstructed from the raw events, with a session that is still open at
     * the end of the window closed at [endTime]. If no events are available
     * the daily buckets are used as a fallback.
     */
    fun queryScreenTimeMillis(startTime: Long, endTime: Long): Long {
        if (endTime <= startTime) return 0L
        val collected = collectForegroundSpans(startTime, endTime)
        if (!collected.sawAny) return queryDailyBucketsMillis(startTime, endTime)
        val screen = merged(screenOnSpans(startTime, endTime))
        val clipped = clipToWindow(collected.spans, startTime, endTime, screen)
        val reconstructed = merged(clipped).sumOf { it.end - it.start }
            .coerceIn(0L, endTime - startTime)
        if (reconstructed == 0L && collected.sawAny) {
            // Events exist but none could be reconstructed (for example an app
            // whose activities never emit a clean RESUME/PAUSE pair). Android's
            // own foreground totals are the same source Digital Wellbeing uses.
            val bucket = queryDailyBucketsMillis(startTime, endTime)
            if (bucket > 0L) return bucket
        }
        return reconstructed
    }

    /**
     * One pass over the event stream that returns the true screen time *and*
     * per-app totals for the same window. Screen time is the union of the
     * foreground intervals (so split-screen and duplicate activity events are
     * counted once) intersected with the screen-on intervals, which is what
     * Digital Wellbeing reports.
     */
    fun usageSnapshot(
        startTime: Long,
        endTime: Long,
        appLimit: Int = 0
    ): UsageSnapshot {
        if (endTime <= startTime) return UsageSnapshot(0L, emptyList())
        val collected = collectForegroundSpans(startTime, endTime)
        val screen = merged(screenOnSpans(startTime, endTime))
        val clipped = clipToWindow(collected.spans, startTime, endTime, screen)
        val screenMillis = merged(clipped).sumOf { it.end - it.start }
            .coerceIn(0L, endTime - startTime)
        val sessions = clipped
            .map { ForegroundSession(it.packageName, it.start, it.end) }
            .sortedWith(compareBy<ForegroundSession> { it.startMillis }.thenBy { it.endMillis })
        val switchVelocityPer10Min = switchVelocityPer10Min(sessions)
        val rapidBounceRatio = rapidBounceRatio(sessions)

        if (!collected.sawAny || (screenMillis == 0L && collected.spans.isEmpty())) {
            // No usable reconstructed spans: fall back to Android's own per-app
            // foreground totals (the Digital Wellbeing source of truth).
            return UsageSnapshot(
                screenTimeMillis = queryDailyBucketsMillis(startTime, endTime),
                apps = queryAppUsageBuckets(startTime, endTime),
                sessions = sessions,
                switchVelocityPer10Min = switchVelocityPer10Min,
                rapidBounceRatio = rapidBounceRatio
            )
        }

        val launches = countLaunches(
            usageStatsManager ?: return UsageSnapshot(
                screenTimeMillis = screenMillis,
                apps = emptyList(),
                sessions = sessions,
                switchVelocityPer10Min = switchVelocityPer10Min,
                rapidBounceRatio = rapidBounceRatio
            ),
            startTime,
            endTime
        )
        var apps = clipped.groupBy { it.packageName }.map { (pkg, spans) ->
            val mergedSpans = merged(spans)
            AppUsageAggregate(
                packageName = pkg,
                totalTimeForegroundMillis = mergedSpans.sumOf { it.end - it.start },
                launchCount = launches[pkg] ?: 0,
                nightMillis = mergedSpans.sumOf { nightOverlap(it.start, it.end) },
                midnightMillis = mergedSpans.sumOf { midnightOverlap(it.start, it.end) }
            )
        }.filter { it.totalTimeForegroundMillis > 0 }
            .sortedByDescending { it.totalTimeForegroundMillis }

        if (appLimit > 0) apps = apps.take(appLimit)
        return UsageSnapshot(screenMillis, apps, sessions, switchVelocityPer10Min, rapidBounceRatio)
    }

    /** Whole-day fallback used only when the event stream is empty. */
    private fun queryDailyBucketsMillis(startTime: Long, endTime: Long): Long {
        val manager = usageStatsManager ?: return 0L
        return try {
            manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime)
                ?.filterNot { isExcluded(it.packageName ?: "") }
                ?.sumOf { it.totalTimeInForeground }
                ?.coerceIn(0L, (endTime - startTime).coerceAtLeast(0L))
                ?: 0L
        } catch (e: SecurityException) {
            0L
        }
    }

    // ── Interval helpers ────────────────────────────────────────────────────

    private data class Span(val start: Long, val end: Long, val packageName: String)

    private data class Interval(val start: Long, val end: Long)

    private data class CollectedSpans(val sawAny: Boolean, val spans: List<Span>)

    private fun collectForegroundSpans(startTime: Long, endTime: Long): CollectedSpans {
        val manager = usageStatsManager ?: return CollectedSpans(false, emptyList())
        // Spans are keyed by *activity instance*, not just package. Chrome (and
        // most modern apps) resume several activities with the same package name;
        // a STOPPED event for one activity must not close the span of another
        // that is still on screen. Keying by package alone made those apps read
        // as 0 minutes even though Android's own Digital Wellbeing counted them.
        val open = HashMap<String, Long>()
        val spans = mutableListOf<Span>()
        var sawAny = false
        try {
            // Look behind the window so a session that started before midnight
            // still contributes the part that falls inside the window.
            val events = manager.queryEvents(startTime - LOOK_BACK_MILLIS, endTime)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                if (isExcluded(pkg)) continue
                val ts = event.timeStamp
                val key = activityKey(pkg, event)
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                        sawAny = true
                        if (!open.containsKey(key)) open[key] = ts
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.MOVE_TO_BACKGROUND,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val startedAt = open.remove(key)
                        if (startedAt != null) {
                            sawAny = true
                            if (ts > startedAt) spans.add(Span(startedAt, ts, pkg))
                        }
                    }
                }
            }
        } catch (e: SecurityException) {
            return CollectedSpans(false, emptyList())
        }
        for ((key, startedAt) in open) {
            val pkg = key.substringBefore('|')
            if (endTime > startedAt) spans.add(Span(startedAt, endTime, pkg))
        }
        return CollectedSpans(sawAny, spans)
    }

    /**
     * Identity for one on-screen activity. Keying by class (in addition to the
     * package) stops a STOPPED event for one activity from closing the span of
     * a different activity of the same app that is still visible — the reason
     * multi-activity apps used to read as 0 minutes.
     */
    private fun activityKey(packageName: String, event: UsageEvents.Event): String =
        "$packageName|${event.className ?: ""}"

    /** Moments the display was actually on, so idle foreground apps do not count. */
    private fun screenOnSpans(startTime: Long, endTime: Long): List<Span> {
        val manager = usageStatsManager ?: return emptyList()
        val spans = mutableListOf<Span>()
        var onAt: Long? = null
        try {
            val events = manager.queryEvents(startTime - LOOK_BACK_MILLIS, endTime)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                when (event.eventType) {
                    UsageEvents.Event.SCREEN_INTERACTIVE -> {
                        if (onAt == null) onAt = event.timeStamp
                    }
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                    UsageEvents.Event.DEVICE_SHUTDOWN -> {
                        val startedAt = onAt
                        if (startedAt != null) {
                            if (event.timeStamp > startedAt) {
                                spans.add(Span(startedAt, event.timeStamp, ""))
                            }
                            onAt = null
                        }
                    }
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        }
        onAt?.let { if (endTime > it) spans.add(Span(it, endTime, "")) }
        return spans
    }

    private fun clipToWindow(
        spans: List<Span>,
        startTime: Long,
        endTime: Long,
        screen: List<Interval>
    ): List<Span> {
        val clamped = spans.mapNotNull { span ->
            val a = maxOf(span.start, startTime)
            val b = minOf(span.end, endTime)
            if (b > a) Span(a, b, span.packageName) else null
        }
        if (screen.isEmpty()) return clamped
        return clamped.flatMap { span ->
            screen.mapNotNull { on ->
                val a = maxOf(span.start, on.start)
                val b = minOf(span.end, on.end)
                if (b > a) Span(a, b, span.packageName) else null
            }
        }
    }

    private fun merged(spans: List<Span>): List<Interval> {
        if (spans.isEmpty()) return emptyList()
        val sorted = spans.sortedBy { it.start }
        val out = mutableListOf<Interval>()
        var start = sorted.first().start
        var end = sorted.first().end
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            if (next.start <= end) {
                end = maxOf(end, next.end)
            } else {
                out.add(Interval(start, end))
                start = next.start
                end = next.end
            }
        }
        out.add(Interval(start, end))
        return out
    }

    /** Milliseconds inside the scope's night window, 22:00–06:00. */
    private fun nightOverlap(start: Long, end: Long): Long =
        overlapWithDailyWindow(start, end, 22, 6)

    /** Milliseconds between midnight and 04:00 — the "midnight usage" rule. */
    private fun midnightOverlap(start: Long, end: Long): Long =
        overlapWithDailyWindow(start, end, 0, 4)

    private fun overlapWithDailyWindow(start: Long, end: Long, fromHour: Int, toHour: Int): Long {
        if (end <= start) return 0L
        var total = 0L
        val day = java.util.Calendar.getInstance().apply {
            timeInMillis = start
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, -1)
        }
        while (day.timeInMillis < end) {
            val windowStart = (day.clone() as java.util.Calendar).apply {
                set(java.util.Calendar.HOUR_OF_DAY, fromHour)
            }.timeInMillis
            val windowEnd = (day.clone() as java.util.Calendar).apply {
                if (toHour <= fromHour) add(java.util.Calendar.DAY_OF_YEAR, 1)
                set(java.util.Calendar.HOUR_OF_DAY, toHour)
            }.timeInMillis
            val a = maxOf(start, windowStart)
            val b = minOf(end, windowEnd)
            if (b > a) total += b - a
            day.add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        return total
    }

    data class ForegroundSession(
        val packageName: String,
        val startMillis: Long,
        val endMillis: Long
    ) {
        val durationMillis: Long get() = (endMillis - startMillis).coerceAtLeast(0L)
    }

    data class UsageSnapshot(
        val screenTimeMillis: Long,
        val apps: List<AppUsageAggregate>,
        val sessions: List<ForegroundSession> = emptyList(),
        val switchVelocityPer10Min: Int = 0,
        val rapidBounceRatio: Float = 0f
    )

    /** Queries total screen time across all packages in minutes for the window. */
    fun queryTotalScreenTimeMinutes(startTime: Long, endTime: Long): Int =
        (queryScreenTimeMillis(startTime, endTime) / (1000 * 60)).toInt()

    /** Screen time in minutes since local midnight — the number parents expect. */
    fun todayScreenTimeMinutes(): Int {
        val start = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        return queryTotalScreenTimeMinutes(start, System.currentTimeMillis())
    }

    /**
     * Launchers, the system UI and PhenoGuard itself are not "screen time" the
     * parent cares about; counting them inflates every number on the dashboard.
     */
    private fun isExcluded(packageName: String): Boolean {
        if (packageName.isEmpty()) return true
        if (packageName == context.packageName) return true
        if (packageName.contains("launcher", ignoreCase = true)) return true
        if (packageName.contains("systemui", ignoreCase = true)) return true
        return packageName == "android" ||
            packageName == "com.android.settings" ||
            packageName.contains("inputmethod", ignoreCase = true)
    }

    /**
     * The app the user is in right now, reconstructed from the event stream:
     * the most recent foreground event not followed by a pause.
     *
     * Returns null when nothing is in the foreground (phone idle / locked).
     */
    fun currentForegroundPackage(lookBackMillis: Long = 12 * 60 * 60 * 1000L): String? {
        val manager = usageStatsManager ?: return null
        val end = System.currentTimeMillis()
        return try {
            val events = manager.queryEvents(end - lookBackMillis, end)
            val event = UsageEvents.Event()
            // Track activity instances so a STOPPED event for one activity does
            // not hide another activity of the same app that is still visible.
            val open = HashMap<String, Long>()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                if (isExcluded(pkg)) continue
                val key = activityKey(pkg, event)
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> open[key] = event.timeStamp
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.MOVE_TO_BACKGROUND,
                    UsageEvents.Event.ACTIVITY_STOPPED -> open.remove(key)
                }
            }
            open.keys.firstOrNull()?.substringBefore('|')
        } catch (e: SecurityException) {
            null
        }
    }

    /** Human-readable label for a package, falling back to a cleaned-up name. */
    fun appLabel(packageName: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrElse { prettyPackageName(packageName) }

    private fun prettyPackageName(packageName: String): String =
        packageName.substringAfterLast('.')
            .replace('_', ' ')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.getDefault()) else it.toString() }

    /** Start of the current local day in epoch millis. */
    fun startOfToday(): Long = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Top apps for a window, already sorted by foreground time. */
    fun topApps(startTime: Long, endTime: Long, limit: Int = 6): List<AppUsageAggregate> =
        queryAppUsage(startTime, endTime).take(limit)

    companion object {
        /**
         * Maximum number of distinct package-to-package transitions inside any rolling
         * 10-minute window. A transition counts when the foreground package changes
         * from one session to the next (sorted by start time). Same-package back-to-back
         * sessions do not count.
         */
        fun switchVelocityPer10Min(sessions: List<ForegroundSession>): Int {
            val ordered = sessions
                .filter { it.endMillis > it.startMillis }
                .sortedWith(compareBy<ForegroundSession> { it.startMillis }.thenBy { it.endMillis })
            if (ordered.size < 2) return 0

            val transitionTimes = ArrayList<Long>(ordered.size - 1)
            var previousPackage = ordered.first().packageName
            for (i in 1 until ordered.size) {
                val current = ordered[i]
                if (current.packageName != previousPackage) {
                    transitionTimes.add(current.startMillis)
                    previousPackage = current.packageName
                }
            }
            if (transitionTimes.isEmpty()) return 0

            val window = 10 * 60 * 1000L
            var left = 0
            var maxCount = 0
            for (right in transitionTimes.indices) {
                val rightTime = transitionTimes[right]
                while (left <= right && rightTime - transitionTimes[left] > window) left++
                val count = right - left + 1
                if (count > maxCount) maxCount = count
            }
            return maxCount
        }

        /**
         * Fraction of foreground sessions shorter than 30 seconds.
         * Returns 0f when there are no valid sessions.
         */
        fun rapidBounceRatio(sessions: List<ForegroundSession>): Float {
            val valid = sessions.filter { it.endMillis > it.startMillis }
            if (valid.isEmpty()) return 0f
            val bounces = valid.count { it.durationMillis < 30_000L }
            return (bounces.toFloat() / valid.size.toFloat()).coerceIn(0f, 1f)
        }
    }

    /**
     * Internal aggregate of per-package foreground usage over a date range.
     */
    data class AppUsageAggregate(
        val packageName: String,
        val totalTimeForegroundMillis: Long,
        val launchCount: Int,
        val nightMillis: Long = 0L,
        val midnightMillis: Long = 0L
    )

    /**
     * Queries per-package screen time and launch counts for the requested range.
     * Sessions are merged and clipped to the screen-on time, so the totals add
     * up to the same number as [queryScreenTimeMillis].
     */
    fun queryAppUsage(startTime: Long, endTime: Long): List<AppUsageAggregate> =
        usageSnapshot(startTime, endTime).apps

    /** Whole-day fallback, only used when the event stream has no data. */
    private fun queryAppUsageBuckets(startTime: Long, endTime: Long): List<AppUsageAggregate> {
        val manager = usageStatsManager ?: return emptyList()
        return try {
            val stats = manager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                startTime,
                endTime
            ) ?: return emptyList()

            val byPackage = mutableMapOf<String, AppUsageAggregate>()
            for (stat in stats) {
                val pkg = stat.packageName ?: continue
                if (isExcluded(pkg)) continue
                val existing = byPackage[pkg]
                byPackage[pkg] = AppUsageAggregate(
                    packageName = pkg,
                    totalTimeForegroundMillis =
                        (existing?.totalTimeForegroundMillis ?: 0L) + stat.totalTimeInForeground,
                    launchCount = existing?.launchCount ?: 0
                )
            }

            val launchCounts = countLaunches(manager, startTime, endTime)
            byPackage.forEach { (pkg, agg) ->
                byPackage[pkg] = agg.copy(launchCount = launchCounts[pkg] ?: 0)
            }

            byPackage.values
                .filter { it.totalTimeForegroundMillis > 0 }
                .sortedByDescending { it.totalTimeForegroundMillis }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    private fun countLaunches(
        manager: UsageStatsManager,
        startTime: Long,
        endTime: Long
    ): Map<String, Int> {
        val launchCounts = mutableMapOf<String, Int>()
        try {
            val usageEvents = manager.queryEvents(startTime, endTime)
            val event = UsageEvents.Event()
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    val pkg = event.packageName ?: continue
                    launchCounts[pkg] = (launchCounts[pkg] ?: 0) + 1
                }
            }
        } catch (e: SecurityException) {
            // no permission
        }
        return launchCounts
    }

    /**
     * Total app launches in the given time window (used by the focus timer).
     */
    fun countLaunchesBetween(startTime: Long, endTime: Long): Int {
        val manager = usageStatsManager ?: return 0
        return countLaunches(manager, startTime, endTime).values.sum()
    }
}
