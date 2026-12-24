package com.phenoguard.app.ml

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.system.measureNanoTime

/**
 * 8-feature on-device MLP classifier exported by ml_pipeline/train_and_eval.py.
 *
 * Input order MUST match feature_scaler.json / training:
 * [total_mins, night_ratio, midnight_mins, heavy_app_ratio,
 *  switch_velocity_10m, rapid_bounce_ratio, slouch_score, risky_streak]
 */
class MlRiskClassifier(private val context: Context) {

    data class Result(
        val verdict: String,
        val probabilities: FloatArray,
        val inferenceLatencyMicros: Long,
        val normalizedInput: FloatArray
    ) {
        val confidencePercent: Int
            get() = ((probabilities.maxOrNull() ?: 0f) * 100f).roundToInt().coerceIn(0, 100)

        val riskProbability: Float
            get() = (probabilities.getOrElse(2) { 0f } + probabilities.getOrElse(3) { 0f }).coerceIn(0f, 1f)
    }

    data class Scaler(
        val featureNames: List<String>,
        val mean: FloatArray,
        val std: FloatArray,
        val classNames: List<String>
    )

    private var interpreter: Interpreter? = null
    private val scaler: Scaler by lazy { loadScaler() }

    init {
        loadModel()
    }

    fun classNames(): List<String> = scaler.classNames

    fun featureNames(): List<String> = scaler.featureNames

    fun normalize(features: FloatArray): FloatArray = normalizeWith(features, scaler.mean, scaler.std)

    companion object {
        private const val TAG = "MlRiskClassifier"

        fun normalizeWith(features: FloatArray, mean: FloatArray, std: FloatArray): FloatArray {
            val out = FloatArray(mean.size)
            for (i in out.indices) {
                val m = mean.getOrElse(i) { 0f }
                val s = std.getOrElse(i) { 1f }.let { if (it == 0f) 1f else it }
                val x = features.getOrElse(i) { 0f }
                out[i] = (x - m) / s
            }
            return out
        }
    }

    fun classify(rawFeatures: FloatArray): Result {
        val x = normalize(rawFeatures)
        val probs = FloatArray(4)
        val itp = interpreter
        val latency = measureNanoTime {
            if (itp != null) {
                try {
                    val input = arrayOf(x)
                    val output = Array(1) { FloatArray(4) }
                    itp.run(input, output)
                    val raw = output[0]
                    // model ends with softmax already, but keep it safe
                    val sum = raw.sum()
                    if (sum in 0.99f..1.01f && raw.all { v -> v >= 0f }) {
                        raw.copyInto(probs)
                    } else {
                        softmax(raw).copyInto(probs)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "ML inference failed, using heuristic fallback", e)
                    heuristicFallback(rawFeatures).copyInto(probs)
                }
            } else {
                heuristicFallback(rawFeatures).copyInto(probs)
            }
        }
        val idx = probs.indices.maxByOrNull { probs[it] } ?: 0
        val verdict = scaler.classNames.getOrElse(idx) { "HEALTHY" }
        return Result(verdict, probs, latency / 1000L, x)
    }

    /** Exposed for RiskExplainer: classify already-normalized vector. */
    fun classifyNormalized(normalized: FloatArray): FloatArray {
        val probs = FloatArray(4)
        val itp = interpreter
        if (itp != null) {
            try {
                val output = Array(1) { FloatArray(4) }
                itp.run(arrayOf(normalized.copyOf()), output)
                val raw = output[0]
                val sum = raw.sum()
                if (sum in 0.99f..1.01f && raw.all { v -> v >= 0f }) raw.copyInto(probs) else softmax(raw).copyInto(probs)
                return probs
            } catch (_: Exception) {
            }
        }
        // fallback: denormalize roughly not possible here; return uniform
        for (i in probs.indices) probs[i] = 0.25f
        return probs
    }

    fun healthyBaselineRaw(): FloatArray = floatArrayOf(
        60f,   // total_mins
        0.05f, // night_ratio
        0f,    // midnight_mins
        0.10f, // heavy_app_ratio
        3f,    // switch_velocity_10m
        0.10f, // rapid_bounce_ratio
        0.10f, // slouch_score
        0f     // risky_streak
    )

    private fun heuristicFallback(f: FloatArray): FloatArray {
        val total = f.getOrElse(0) { 0f }
        val night = f.getOrElse(1) { 0f }
        val midnight = f.getOrElse(2) { 0f }
        val heavy = f.getOrElse(3) { 0f }
        val switches = f.getOrElse(4) { 0f }
        val bounce = f.getOrElse(5) { 0f }
        val slouch = f.getOrElse(6) { 0f }
        val streak = f.getOrElse(7) { 0f }
        var score = 0f
        score += (total / 360f).coerceIn(0f, 1f) * 0.30f
        score += night.coerceIn(0f, 1f) * 0.15f
        score += (midnight / 60f).coerceIn(0f, 1f) * 0.15f
        score += heavy.coerceIn(0f, 1f) * 0.10f
        score += (switches / 40f).coerceIn(0f, 1f) * 0.10f
        score += bounce.coerceIn(0f, 1f) * 0.08f
        score += slouch.coerceIn(0f, 1f) * 0.07f
        score += (streak / 7f).coerceIn(0f, 1f) * 0.05f
        val h = (1f - score).coerceIn(0f, 1f)
        val good = (0.5f - kotlin.math.abs(score - 0.35f)).coerceIn(0f, 1f)
        val risky = (0.5f - kotlin.math.abs(score - 0.65f)).coerceIn(0f, 1f)
        val needs = score.coerceIn(0f, 1f)
        return softmax(floatArrayOf(h * 2f, good * 1.5f, risky * 1.8f, needs * 2.2f))
    }

    private fun softmax(logits: FloatArray): FloatArray {
        var max = Float.NEGATIVE_INFINITY
        for (v in logits) if (v > max) max = v
        var sum = 0f
        val out = FloatArray(logits.size)
        for (i in logits.indices) {
            out[i] = exp((logits[i] - max).toDouble()).toFloat()
            sum += out[i]
        }
        if (sum > 0f) for (i in out.indices) out[i] /= sum
        return out
    }

    private fun loadModel() {
        try {
            val buffer = loadModelFile(context, "risk_model.tflite")
            val options = Interpreter.Options().apply { setNumThreads(2) }
            interpreter = Interpreter(buffer, options)
            Log.d(TAG, "Loaded risk_model.tflite")
        } catch (e: Exception) {
            Log.w(TAG, "risk_model.tflite unavailable, using fallback: ${e.message}")
            interpreter = null
        }
    }

    private fun loadScaler(): Scaler {
        return try {
            context.assets.open("feature_scaler.json").bufferedReader().use { reader ->
                val json = JSONObject(reader.readText())
                val names = json.optJSONArray("feature_names")
                val means = json.optJSONArray("mean")
                val stds = json.optJSONArray("std")
                val classes = json.optJSONArray("class_names")
                fun arr(a: org.json.JSONArray?, fallback: Int): FloatArray {
                    val n = a?.length() ?: fallback
                    return FloatArray(n) { i -> a?.optDouble(i, 0.0)?.toFloat() ?: 0f }
                }
                fun namesArr(a: org.json.JSONArray?, fallback: List<String>): List<String> {
                    if (a == null) return fallback
                    return List(a.length()) { i -> a.optString(i, fallback.getOrElse(i) { "" }) }
                }
                val defaultNames = listOf("total_mins","night_ratio","midnight_mins","heavy_app_ratio","switch_velocity_10m","rapid_bounce_ratio","slouch_score","risky_streak")
                val defaultClasses = listOf("HEALTHY","GOOD","RISKY","NEEDS_ACTION")
                Scaler(
                    featureNames = namesArr(names, defaultNames),
                    mean = arr(means, 8),
                    std = arr(stds, 8).map { if (it == 0f) 1f else it }.toFloatArray(),
                    classNames = namesArr(classes, defaultClasses)
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "feature_scaler.json unavailable, using defaults: ${e.message}")
            Scaler(
                featureNames = listOf("total_mins","night_ratio","midnight_mins","heavy_app_ratio","switch_velocity_10m","rapid_bounce_ratio","slouch_score","risky_streak"),
                mean = floatArrayOf(196.02f, 0.3178f, 11.27f, 0.4007f, 14.87f, 0.3629f, 0.3905f, 1.425f),
                std = floatArrayOf(108.92f, 0.2499f, 14.647f, 0.2570f, 11.299f, 0.2605f, 0.2544f, 1.587f),
                classNames = listOf("HEALTHY","GOOD","RISKY","NEEDS_ACTION")
            )
        }
    }

    private fun loadModelFile(context: Context, fileName: String): MappedByteBuffer {
        val fd = context.assets.openFd(fileName)
        FileInputStream(fd.fileDescriptor).use { input ->
            val channel = input.channel
            return channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
    }

    fun close() {
        try { interpreter?.close() } catch (_: Exception) {}
        interpreter = null
    }


}

