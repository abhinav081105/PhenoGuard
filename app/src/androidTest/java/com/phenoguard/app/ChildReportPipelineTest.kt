package com.phenoguard.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.SharedReportEntity
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.domain.report.WeeklyReport
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device check of the parent's report pipeline:
 * build a child report → JSON → parse → store → read back.
 *
 * This is the same code the Child tab uses, and it runs on the real Android
 * `org.json` implementation (which a JVM unit test cannot do).
 */
@RunWith(AndroidJUnit4::class)
class ChildReportPipelineTest {

    private fun record(date: String, minutes: Int, risk: Int) = UsageRecordEntity(
        dateString = date,
        timestamp = 1761200000000,
        lateNightRatio = 0.05f,
        appSwitchVelocity = 0.4f,
        sessionRestartFrequency = 0.2f,
        totalScreenTimeMinutes = minutes,
        totalInteractionCount = 120,
        predictedRiskTier = risk,
        riskProbabilityPercent = 54,
        primaryDriverFeature = "Late-Night",
        isBaselineFlagged = false
    )

    @Test
    fun reportRoundTripsThroughJsonAndDatabase() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val today = LocalDate.now()
        val records = listOf(
            record(today.minusDays(2).toString(), 121, 1),
            record(today.minusDays(1).toString(), 205, 2),
            record(today.toString(), 150, 1)
        )
        val apps = listOf(
            UsageReportTransfer.ReportApp("com.instagram.android", "Instagram", 52, 14),
            UsageReportTransfer.ReportApp("com.google.android.youtube", "YouTube", 41, 9)
        )

        val json = UsageReportTransfer.buildReportJson(
            deviceName = "Infinix HOT 30",
            apps = apps,
            records = records,
            deviceId = "androidTest-child",
            familyCode = "test-family-key"
        )

        // 1. Recognised as a report
        assertEquals(true, UsageReportTransfer.isReportJson(json))

        // 2. Parses back into the same shape
        val detail = UsageReportTransfer.parseReportJson(json)
        assertNotNull(detail)
        assertEquals("Infinix HOT 30", detail!!.deviceName)
        assertEquals(2, detail.apps.size)
        assertEquals("Instagram", detail.apps.first().label)
        assertEquals(3, detail.records.size)

        // 3. Produces a seven day series with the right values
        val points = WeeklyReport.build(detail.records, today)
        assertEquals(7, points.size)
        assertEquals(205, points.first { it.date == today.minusDays(1).toString() }.minutes)

        // 4. Survives a database round trip (this is what the Child tab reads)
        val dao = AppDatabase.getInstance(context).sharedReportDao()
        dao.insert(
            SharedReportEntity(
                deviceName = detail.deviceName,
                generatedAt = detail.generatedAt,
                jsonContent = json,
                deviceId = detail.deviceId,
                familyCode = detail.familyCode
            )
        )
        val stored = dao.getAll()
        val latest = stored.maxByOrNull { it.generatedAt }
        assertNotNull(latest)
        val storedDetail = UsageReportTransfer.parseReportJson(latest!!.jsonContent)
        assertEquals("Infinix HOT 30", storedDetail?.deviceName)
        assertEquals(3, storedDetail?.records?.size)
    }
}
