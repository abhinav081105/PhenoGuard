package com.phenoguard.app.data.collector

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.PostureSampleEntity
import com.phenoguard.app.domain.risk.AppCategory
import com.phenoguard.app.domain.risk.AppRiskClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Samples a single front-camera frame at most once every 5 minutes, only when:
 * - screen is interactive
 * - a heavy/social/video app is in the foreground
 * - camera permission is granted
 *
 * Extracts only headEulerAngleX and faceBoundingBoxRatio into a normalized slouch score.
 * No image is saved; ImageProxy is closed immediately.
 */
object PostureMonitor {

    private const val TAG = "PostureMonitor"
    private const val PREFS = "phenoguard_posture"
    private const val KEY_LAST_SAMPLE = "last_sample_ms"
    private const val MIN_INTERVAL_MS = 5 * 60 * 1000L

    private val HEAVY_CATEGORIES = setOf(
        AppCategory.SOCIAL,
        AppCategory.SHORT_VIDEO,
        AppCategory.VIDEO,
        AppCategory.GAMING
    )

    suspend fun sampleIfEligible(context: Context): Float? = withContext(Dispatchers.Main) {
        val app = context.applicationContext
        if (!isInteractive(app)) return@withContext null
        if (!hasCameraPermission(app)) return@withContext 0.0f
        if (!isEligibleForegroundApp(app)) return@withContext null
        if (!canSampleNow(app)) return@withContext null

        val score = withTimeoutOrNull(12_000L) { captureAndScore(app) } ?: 0.0f
        markSampled(app)
        runCatching {
            AppDatabase.getInstance(app).postureDao().insert(
                PostureSampleEntity(timestamp = System.currentTimeMillis(), slouchScore = score)
            )
        }.onFailure { Log.w(TAG, "Could not store posture sample", it) }
        score
    }

    private fun isInteractive(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isInteractive
    }

    private fun hasCameraPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun isEligibleForegroundApp(context: Context): Boolean {
        val stats = UsageStatsHelper(context)
        val pkg = stats.currentForegroundPackage(lookBackMillis = 15_000L) ?: return false
        val label = stats.appLabel(pkg)
        val category = AppRiskClassifier.categoryOf(pkg, label)
        return category in HEAVY_CATEGORIES
    }

    private fun canSampleNow(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_SAMPLE, 0L)
        return System.currentTimeMillis() - last >= MIN_INTERVAL_MS
    }

    private fun markSampled(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_SAMPLE, System.currentTimeMillis()).apply()
    }

    private suspend fun captureAndScore(context: Context): Float = suspendCancellableCoroutine { cont ->
        val executor = Executors.newSingleThreadExecutor()
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = runCatching { providerFuture.get() }.getOrNull()
            if (provider == null) {
                executor.shutdown()
                if (cont.isActive) cont.resume(0.0f)
                return@addListener
            }

            val lifecycleOwner = OneShotLifecycleOwner()
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            val detector = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                    .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                    .setMinFaceSize(0.15f)
                    .build()
            )

            var done = false
            fun finish(score: Float) {
                if (done) return
                done = true
                runCatching { provider.unbindAll() }
                runCatching { lifecycleOwner.destroy() }
                runCatching { detector.close() }
                executor.shutdown()
                if (cont.isActive) cont.resume(score)
            }

            analysis.setAnalyzer(executor) { imageProxy ->
                if (done) {
                    imageProxy.close()
                    return@setAnalyzer
                }
                analyzeProxy(detector, imageProxy) { score ->
                    finish(score)
                }
            }

            val bound = runCatching {
                lifecycleOwner.start()
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    analysis
                )
            }.isSuccess

            if (!bound) {
                finish(0.0f)
            }

            cont.invokeOnCancellation { runCatching { finish(0.0f) } }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun analyzeProxy(
        detector: com.google.mlkit.vision.face.FaceDetector,
        imageProxy: ImageProxy,
        onDone: (Float) -> Unit
    ) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            onDone(0.0f)
            return
        }
        val rotation = imageProxy.imageInfo.rotationDegrees
        val imageWidth = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
        val imageHeight = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
        val image = InputImage.fromMediaImage(mediaImage, rotation)

        detector.process(image)
            .addOnSuccessListener { faces ->
                val score = faces.maxOfOrNull { face ->
                    val box = face.boundingBox
                    val faceArea = (box.width().coerceAtLeast(0) * box.height().coerceAtLeast(0)).toFloat()
                    val frameArea = (imageWidth.coerceAtLeast(1) * imageHeight.coerceAtLeast(1)).toFloat()
                    val ratio = (faceArea / frameArea).coerceIn(0f, 1f)
                    val pitch = face.headEulerAngleX // positive = looking up, negative = looking down
                    scoreFrom(pitch, ratio)
                } ?: 0.0f
                imageProxy.close()
                onDone(score)
            }
            .addOnFailureListener {
                imageProxy.close()
                onDone(0.0f)
            }
    }

    internal fun scoreFrom(headEulerAngleX: Float, faceBoundingBoxRatio: Float): Float {
        // Looking down/slouched usually gives negative pitch on many devices; use downward magnitude.
        val downward = max(0f, -headEulerAngleX)
        val pitchScore = (downward / 25f).coerceIn(0f, 1f)
        // Closer face = larger bbox ratio. Typical neutral phone distance ~0.08-0.18; close/slouched >0.28.
        val proximityScore = ((faceBoundingBoxRatio - 0.12f) / 0.25f).coerceIn(0f, 1f)
        return (0.55f * pitchScore + 0.45f * proximityScore).coerceIn(0f, 1f)
    }

    private class OneShotLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
        fun start() {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        fun destroy() {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
    }
}
