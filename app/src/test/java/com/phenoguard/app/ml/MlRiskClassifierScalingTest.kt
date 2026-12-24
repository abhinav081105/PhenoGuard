package com.phenoguard.app.ml

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MlRiskClassifierScalingTest {

    @Test
    fun `normalizeWith uses mean and std`() {
        val features = floatArrayOf(196.02f, 0.3178f, 11.27f, 0.4007f, 14.87f, 0.3629f, 0.3905f, 1.425f)
        val mean = floatArrayOf(196.02f, 0.3178f, 11.27f, 0.4007f, 14.87f, 0.3629f, 0.3905f, 1.425f)
        val std = floatArrayOf(108.92f, 0.2499f, 14.647f, 0.2570f, 11.299f, 0.2605f, 0.2544f, 1.587f)

        val out = MlRiskClassifier.normalizeWith(features, mean, std)

        assertArrayEquals(FloatArray(8) { 0f }, out, 0.0001f)
    }

    @Test
    fun `normalizeWith handles zero std and missing values`() {
        val features = floatArrayOf(10f)
        val mean = floatArrayOf(5f, 1f)
        val std = floatArrayOf(0f, 2f)

        val out = MlRiskClassifier.normalizeWith(features, mean, std)

        assertEquals(2, out.size)
        assertEquals(5f, out[0], 0.0001f) // (10-5)/1 fallback
        assertEquals(-0.5f, out[1], 0.0001f) // missing feature defaults to 0
    }

    @Test
    fun `formatDrivers renders top human readable labels with percentages`() {
        val drivers = listOf(
            RiskExplainer.Driver(4, "switch_velocity_10m", "Rapid app switching", 34, 0.2f),
            RiskExplainer.Driver(1, "night_ratio", "Late-night usage", 29, 0.1f),
            RiskExplainer.Driver(0, "total_mins", "High screen time", 12, 0.05f)
        )

        val lines = RiskExplainer.formatDrivers(drivers)

        assertEquals(listOf(
            "Rapid app switching (+34%)",
            "Late-night usage (+29%)",
            "High screen time (+12%)"
        ), lines)
    }

    @Test
    fun `parseDriverLabels round trips formatted payload`() {
        val json = """[{"name":"switch_velocity_10m","label":"Rapid app switching","pct":34},{"name":"night_ratio","label":"Late-night usage","pct":29}]"""
        val labels = RiskExplainer.parseDriverLabels(json)
        assertTrue(labels.contains("Rapid app switching (+34%)"))
        assertTrue(labels.contains("Late-night usage (+29%)"))
    }
}
