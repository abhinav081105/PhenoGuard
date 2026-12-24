package com.phenoguard.app.domain

import com.phenoguard.app.data.collector.UsageStatsHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageVelocityMetricsTest {

    private fun session(pkg: String, startMin: Int, durationSec: Int): UsageStatsHelper.ForegroundSession {
        val start = startMin * 60_000L
        return UsageStatsHelper.ForegroundSession(
            packageName = pkg,
            startMillis = start,
            endMillis = start + durationSec * 1_000L
        )
    }

    @Test
    fun `switch velocity counts max distinct package transitions in any rolling 10 minute window`() {
        val sessions = listOf(
            session("com.a", startMin = 0, durationSec = 60),   // A
            session("com.b", startMin = 1, durationSec = 60),   // A->B
            session("com.c", startMin = 2, durationSec = 60),   // B->C
            session("com.a", startMin = 3, durationSec = 60),   // C->A
            session("com.b", startMin = 9, durationSec = 60),   // A->B (still within 10m of t=1m)
            session("com.c", startMin = 12, durationSec = 60),  // B->C (t=1m transition falls out of window)
            session("com.d", startMin = 13, durationSec = 60)   // C->D
        )

        val velocity = UsageStatsHelper.switchVelocityPer10Min(sessions)

        // Windows: [1,2,3,9] => 4 transitions within 10 minutes; later window [9,12,13] => 3.
        assertEquals(4, velocity)
    }

    @Test
    fun `switch velocity ignores same-package back-to-back sessions and unsorted input`() {
        val sessions = listOf(
            session("com.b", startMin = 5, durationSec = 30),
            session("com.a", startMin = 0, durationSec = 30),
            session("com.a", startMin = 1, durationSec = 30), // same package, no transition
            session("com.b", startMin = 2, durationSec = 30), // A->B
            session("com.c", startMin = 11, durationSec = 30) // outside 10-min window from t=2m? 11-2=9 => inside
        )

        val velocity = UsageStatsHelper.switchVelocityPer10Min(sessions)

        // Transitions by start time: t=2 (A->B), t=5 (B->B? no, previous is B), t=11 (B->C). Max in 10m = 2.
        assertEquals(2, velocity)
    }

    @Test
    fun `rapid bounce ratio is fraction of sessions shorter than 30 seconds`() {
        val sessions = listOf(
            session("com.a", startMin = 0, durationSec = 10),  // bounce
            session("com.b", startMin = 1, durationSec = 29),  // bounce
            session("com.c", startMin = 2, durationSec = 30),  // not a bounce (< 30s only)
            session("com.d", startMin = 3, durationSec = 120)  // not a bounce
        )

        val ratio = UsageStatsHelper.rapidBounceRatio(sessions)

        assertEquals(0.5f, ratio, 0.0001f)
    }

    @Test
    fun `rapid bounce ratio returns zero when there are no valid sessions`() {
        val sessions = listOf(
            UsageStatsHelper.ForegroundSession("com.a", startMillis = 1000L, endMillis = 1000L),
            UsageStatsHelper.ForegroundSession("com.b", startMillis = 2000L, endMillis = 1000L)
        )

        assertEquals(0f, UsageStatsHelper.rapidBounceRatio(sessions), 0.0001f)
        assertEquals(0, UsageStatsHelper.switchVelocityPer10Min(sessions))
    }
}
