package com.example.dms.camera

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal enum class CameraPreviewStatus {
    STARTING,
    ACTIVE,
    ERROR,
}

internal data class CameraPreviewState(
    val status: CameraPreviewStatus = CameraPreviewStatus.STARTING,
    val captureFps: Double = 0.0,
    val analyzedFps: Double = 0.0,
    val rotationDegrees: Int = 0,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val analysisLatencyMs: Double = 0.0,
    val framesAnalyzed: Long = 0,
    val errorMessage: String? = null,
)

/**
 * Owns CameraX use cases independently of the Compose UI.
 *
 * Preview is rendered by [PreviewView]. Analysis runs on one background thread
 * with latest-frame backpressure so slow future inference cannot queue stale
 * images. This milestone intentionally performs no pixel or DMS analysis.
 */
internal class CameraPreviewController(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val previewView: PreviewView,
    private val onStateChanged: (CameraPreviewState) -> Unit,
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dms-camera-analysis")
    }
    private val captureFpsEstimator = FrameRateEstimator()
    private val analyzedFpsEstimator = FrameRateEstimator()
    private val closed = AtomicBoolean(false)

    private var cameraProvider: ProcessCameraProvider? = null
    private var previewUseCase: Preview? = null
    private var analysisUseCase: ImageAnalysis? = null
    private var framesAnalyzed = 0L
    private var lastPublishedAtNanos = 0L

    fun start() {
        if (closed.get()) return

        publish(CameraPreviewState())
        val providerFuture = ProcessCameraProvider.getInstance(appContext)
        providerFuture.addListener(
            {
                if (closed.get()) return@addListener
                try {
                    bindUseCases(providerFuture.get())
                } catch (error: Exception) {
                    reportError("Camera initialization failed", error)
                }
            },
            mainExecutor,
        )
    }

    private fun bindUseCases(provider: ProcessCameraProvider) {
        val selector = CameraSelector.DEFAULT_FRONT_CAMERA
        if (!provider.hasCamera(selector)) {
            reportError("This device does not provide a front-facing camera.")
            return
        }

        val resolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(TARGET_WIDTH, TARGET_HEIGHT),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                ),
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { useCase ->
                useCase.setAnalyzer(analysisExecutor, ::analyzeFrame)
            }

        try {
            provider.unbindAll()
            provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            cameraProvider = provider
            previewUseCase = preview
            analysisUseCase = analysis
            publish(CameraPreviewState(status = CameraPreviewStatus.ACTIVE))
            Log.i(TAG, "Front camera preview and analysis use cases are active")
        } catch (error: RuntimeException) {
            analysis.clearAnalyzer()
            reportError("Camera use cases could not be bound", error)
        }
    }

    private fun analyzeFrame(image: ImageProxy) {
        val analysisStartedAt = SystemClock.elapsedRealtimeNanos()
        val captureFps = captureFpsEstimator.record(image.imageInfo.timestamp)

        try {
            // MediaPipe and DMS feature extraction deliberately begin later.
        } catch (error: RuntimeException) {
            Log.e(TAG, "Unexpected frame-analysis error", error)
        } finally {
            val analysisFinishedAt = SystemClock.elapsedRealtimeNanos()
            val analyzedFps = analyzedFpsEstimator.record(analysisFinishedAt)
            val latencyMs = (analysisFinishedAt - analysisStartedAt) / NANOS_PER_MILLISECOND
            val rotationDegrees = image.imageInfo.rotationDegrees
            val dimensions = orientedFrameDimensions(
                width = image.width,
                height = image.height,
                rotationDegrees = rotationDegrees,
            )
            framesAnalyzed += 1

            // ImageProxy must always close, including after future inference errors.
            image.close()

            if (analysisFinishedAt - lastPublishedAtNanos >= UI_UPDATE_INTERVAL_NANOS) {
                lastPublishedAtNanos = analysisFinishedAt
                publish(
                    CameraPreviewState(
                        status = CameraPreviewStatus.ACTIVE,
                        captureFps = captureFps,
                        analyzedFps = analyzedFps,
                        rotationDegrees = rotationDegrees,
                        frameWidth = dimensions.width,
                        frameHeight = dimensions.height,
                        analysisLatencyMs = latencyMs,
                        framesAnalyzed = framesAnalyzed,
                    ),
                )
            }
        }
    }

    private fun reportError(message: String, error: Throwable? = null) {
        if (error == null) {
            Log.e(TAG, message)
        } else {
            Log.e(TAG, message, error)
        }
        publish(
            CameraPreviewState(
                status = CameraPreviewStatus.ERROR,
                errorMessage = message,
            ),
        )
    }

    private fun publish(state: CameraPreviewState) {
        mainExecutor.execute {
            if (!closed.get()) onStateChanged(state)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return

        analysisUseCase?.clearAnalyzer()
        val preview = previewUseCase
        val analysis = analysisUseCase
        if (preview != null && analysis != null) {
            cameraProvider?.unbind(preview, analysis)
        }
        analysisExecutor.shutdownNow()
        Log.i(TAG, "Camera preview controller closed")
    }

    private companion object {
        const val TAG = "DmsCamera"
        const val TARGET_WIDTH = 1280
        const val TARGET_HEIGHT = 720
        const val NANOS_PER_MILLISECOND = 1_000_000.0
        const val UI_UPDATE_INTERVAL_NANOS = 250_000_000L
    }
}
