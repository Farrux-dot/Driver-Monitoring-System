package com.example.dms.camera

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.Camera
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.view.TransformExperimental
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory
import androidx.camera.view.transform.OutputTransform
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import com.example.dms.alerts.AndroidAlertSignalEmitter
import com.example.dms.core.alerts.AlertDecision
import com.example.dms.core.alerts.AlertDisplayState
import com.example.dms.core.alerts.AlertManager
import com.example.dms.core.alerts.VisualAlertLatch
import com.example.dms.core.contracts.RiskState
import com.example.dms.core.features.FacialFeatureMetrics
import com.example.dms.core.features.HeadPose
import com.example.dms.core.features.NormalizedLandmark
import com.example.dms.core.features.measureFacialFeatures
import com.example.dms.core.monitoring.DistractionObservation
import com.example.dms.core.monitoring.DistractionTracker
import com.example.dms.core.monitoring.DrowsinessAssessor
import com.example.dms.core.monitoring.DrowsinessObservation
import com.example.dms.core.monitoring.DriverTemporalMonitor
import com.example.dms.core.monitoring.DriverTemporalObservation
import com.example.dms.core.monitoring.RiskAssessment
import com.example.dms.core.monitoring.RiskEngine
import com.example.dms.performance.DevicePerformanceSampler
import com.example.dms.performance.DevicePerformanceSnapshot
import com.example.dms.performance.FrameGapEstimator
import com.example.dms.performance.captureToDecisionLatencyMs
import com.example.dms.vision.FaceLandmarkDetection
import com.example.dms.vision.FaceLandmarkerProcessor
import com.example.dms.vision.OpenCvHeadPoseEstimator
import com.example.dms.vision.PreviewPoint
import com.example.dms.vision.normalizedLandmarksToPixelCoordinates
import com.example.dms.vision.pixelCoordinatesToPreviewPoints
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
    val decisionLatencyMs: Double? = null,
    val framesAnalyzed: Long = 0,
    val estimatedSkippedFrames: Long = 0,
    val devicePerformance: DevicePerformanceSnapshot = DevicePerformanceSnapshot(),
    val faceDetected: Boolean = false,
    val landmarks: List<NormalizedLandmark> = emptyList(),
    val previewLandmarks: List<PreviewPoint> = emptyList(),
    val featureMetrics: FacialFeatureMetrics? = null,
    val temporalObservation: DriverTemporalObservation? = null,
    val headPose: HeadPose? = null,
    val distractionObservation: DistractionObservation? = null,
    val drowsinessObservation: DrowsinessObservation? = null,
    val riskAssessment: RiskAssessment? = null,
    val alertDecision: AlertDecision? = null,
    val alertDisplay: AlertDisplayState? = null,
    val featureError: String? = null,
    val headPoseError: String? = null,
    val alertOutputError: String? = null,
    val landmarkInferenceLatencyMs: Double? = null,
    val landmarkError: String? = null,
    val errorMessage: String? = null,
)

/**
 * Owns CameraX use cases independently of the Compose UI.
 *
 * Preview is rendered by [PreviewView]. Analysis runs on one background thread
 * with latest-frame backpressure so slow future inference cannot queue stale
 * images. MediaPipe, feature extraction, and temporal observations run off the
 * UI thread. Risk decisions and alerts remain deliberately out of scope.
 */
@androidx.annotation.OptIn(markerClass = [TransformExperimental::class])
internal class CameraPreviewController(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val previewView: PreviewView,
    private val onStateChanged: (CameraPreviewState) -> Unit,
    private val onObservationAnalyzed: (CameraPreviewState, Long, Long) -> Unit = { _, _, _ -> },
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dms-camera-analysis")
    }
    private val captureFpsEstimator = FrameRateEstimator()
    private val analyzedFpsEstimator = FrameRateEstimator()
    private val frameGapEstimator = FrameGapEstimator(NOMINAL_CAMERA_FPS)
    private val devicePerformanceSampler = DevicePerformanceSampler(appContext)
    private val faceLandmarkerProcessor = FaceLandmarkerProcessor(appContext)
    private val temporalMonitor = DriverTemporalMonitor()
    private val distractionTracker = DistractionTracker()
    private val drowsinessAssessor = DrowsinessAssessor()
    private val riskEngine = RiskEngine()
    private val alertManager = AlertManager()
    private val visualAlertLatch = VisualAlertLatch()
    private val alertSignalEmitter = AndroidAlertSignalEmitter(appContext)
    private val lifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_PAUSE -> alertSignalEmitter.cancel()
            Lifecycle.Event.ON_STOP -> close()
            else -> Unit
        }
    }
    private val cameraStateObserver = Observer<CameraState> { cameraState ->
        val error = cameraState.error ?: return@Observer
        if (!closed.get()) {
            alertSignalEmitter.cancel()
            reportError("Front camera became unavailable (CameraX error ${error.code}).")
        }
    }
    private val imageTransformFactory = ImageProxyTransformFactory().apply {
        setUsingRotationDegrees(true)
        // MediaPipe analyzes the complete buffer, so its coordinates are not
        // relative to ImageProxy.cropRect. The shared ViewPort is still used
        // by CameraX when transforming them into PreviewView coordinates.
        setUsingCropRect(false)
    }
    private val closed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var analysisUseCase: ImageAnalysis? = null
    private var framesAnalyzed = 0L
    private var lastPublishedAtNanos = 0L
    private var lastPerformanceSequenceLogged = 0L
    private var lastLandmarkError: String? = null
    private var lastFeatureError: String? = null
    private var lastHeadPoseError: String? = null
    private var headPoseEstimator: OpenCvHeadPoseEstimator? = null

    init {
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
    }

    fun start() {
        if (closed.get() || !started.compareAndSet(false, true)) return

        publish(CameraPreviewState())
        val providerFuture = ProcessCameraProvider.getInstance(appContext)
        providerFuture.addListener(
            {
                if (closed.get()) return@addListener
                try {
                    val provider = providerFuture.get()
                    previewView.doOnLayout {
                        if (!closed.get()) bindUseCases(provider)
                    }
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
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { useCase ->
                useCase.setAnalyzer(analysisExecutor, ::analyzeFrame)
            }

        val viewPort = previewView.viewPort
        if (viewPort == null) {
            analysis.clearAnalyzer()
            reportError("Camera preview layout is not ready for coordinate alignment.")
            return
        }
        val useCaseGroup = UseCaseGroup.Builder()
            .setViewPort(viewPort)
            .addUseCase(preview)
            .addUseCase(analysis)
            .build()

        try {
            provider.unbindAll()
            val camera = provider.bindToLifecycle(lifecycleOwner, selector, useCaseGroup)
            camera.cameraInfo.cameraState.observe(lifecycleOwner, cameraStateObserver)
            cameraProvider = provider
            boundCamera = camera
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
        val frameTimestampNanos = image.imageInfo.timestamp
        val captureFps = captureFpsEstimator.record(frameTimestampNanos)
        val estimatedSkippedFrames = frameGapEstimator.record(frameTimestampNanos)
        val rotationDegrees = image.imageInfo.rotationDegrees
        val dimensions = orientedFrameDimensions(
            width = image.width,
            height = image.height,
            rotationDegrees = rotationDegrees,
        )
        var detection: FaceLandmarkDetection? = null
        var featureMetrics: FacialFeatureMetrics? = null
        var temporalObservation: DriverTemporalObservation? = null
        var headPose: HeadPose? = null
        var distractionObservation: DistractionObservation? = null
        var drowsinessObservation: DrowsinessObservation? = null
        var riskAssessment: RiskAssessment? = null
        var alertDecision: AlertDecision? = null
        var alertDisplay: AlertDisplayState? = null
        var featureError: String? = null
        var headPoseError: String? = null
        var alertOutputError: String? = null
        var landmarkError: String? = null
        var sourceTransform: OutputTransform? = null

        try {
            sourceTransform = imageTransformFactory.getOutputTransform(image)
            detection = faceLandmarkerProcessor.detect(image)
            if (detection.landmarks.isNotEmpty()) {
                try {
                    featureMetrics = measureFacialFeatures(
                        landmarks = detection.landmarks,
                        imageWidth = dimensions.width,
                        imageHeight = dimensions.height,
                    )
                    if (lastFeatureError != null) {
                        Log.i(TAG, "EAR/MOR feature extraction recovered")
                    }
                    lastFeatureError = null
                } catch (error: IllegalArgumentException) {
                    featureError = error.message ?: "EAR/MOR feature extraction failed"
                    if (featureError != lastFeatureError) {
                        Log.e(TAG, "EAR/MOR feature extraction failed", error)
                        lastFeatureError = featureError
                    }
                }
                try {
                    val estimator = headPoseEstimator ?: OpenCvHeadPoseEstimator().also {
                        headPoseEstimator = it
                    }
                    headPose = estimator.estimate(
                        landmarks = detection.landmarks,
                        imageWidth = dimensions.width,
                        imageHeight = dimensions.height,
                    )
                    if (lastHeadPoseError != null) {
                        Log.i(TAG, "Head-pose estimation recovered")
                    }
                    lastHeadPoseError = null
                } catch (error: RuntimeException) {
                    headPoseError = error.message ?: "Head-pose estimation failed"
                    if (headPoseError != lastHeadPoseError) {
                        Log.e(TAG, "Head-pose estimation failed", error)
                        lastHeadPoseError = headPoseError
                    }
                }
            } else {
                lastFeatureError = null
                lastHeadPoseError = null
            }
            if (lastLandmarkError != null) {
                Log.i(TAG, "Face Landmarker recovered")
            }
            lastLandmarkError = null
        } catch (error: RuntimeException) {
            landmarkError = error.message ?: "Face Landmarker inference failed"
            if (landmarkError != lastLandmarkError) {
                Log.e(TAG, "Face Landmarker inference failed", error)
                lastLandmarkError = landmarkError
            }
        } finally {
            val temporal = temporalMonitor.update(
                // Drowsiness requires bilateral closure. The diagnostic/logged
                // average EAR is preserved, while the larger per-eye EAR keeps
                // one noisy or squinting eye from closing the pair.
                averageEar = featureMetrics?.eyes?.bilateralClosureEar,
                openingRatio = featureMetrics?.mouth?.openingRatio,
                timestampSeconds = analysisStartedAt / NANOS_PER_SECOND,
            )
            temporalObservation = temporal
            val timestampSeconds = analysisStartedAt / NANOS_PER_SECOND
            val distraction = if (landmarkError == null) {
                distractionTracker.update(
                    faceDetected = detection?.landmarks?.isNotEmpty() == true,
                    pose = headPose,
                    timestampSeconds = timestampSeconds,
                )
            } else {
                // An inference failure is unavailable evidence, not proof that
                // the driver's face is absent.
                distractionTracker.update(
                    faceDetected = true,
                    pose = null,
                    timestampSeconds = timestampSeconds,
                )
            }
            distractionObservation = distraction
            val drowsiness = drowsinessAssessor.evaluate(temporal, timestampSeconds)
            drowsinessObservation = drowsiness
            val risk = riskEngine.evaluate(
                drowsiness = drowsiness,
                distraction = distraction,
                yawn = temporal.yawn,
            )
            riskAssessment = risk
            val alert = alertManager.update(risk, timestampSeconds)
            alertDecision = alert
            alertDisplay = visualAlertLatch.update(alert, timestampSeconds)
            if (alert.cancelActiveOutput) {
                alertSignalEmitter.cancel()
            }
            if (alert.emitAudio) {
                val signal = alertSignalEmitter.emit(alert.level)
                if (!signal.audioStarted || !signal.vibrationStarted) {
                    alertOutputError = buildString {
                        if (!signal.audioStarted) append("Audio output unavailable")
                        if (!signal.audioStarted && !signal.vibrationStarted) append("; ")
                        if (!signal.vibrationStarted) append("Vibration output unavailable")
                    }
                    Log.w(TAG, alertOutputError)
                }
            }
            val analysisFinishedAt = SystemClock.elapsedRealtimeNanos()
            val analyzedFps = analyzedFpsEstimator.record(analysisFinishedAt)
            val latencyMs = (analysisFinishedAt - analysisStartedAt) / NANOS_PER_MILLISECOND
            val decisionLatencyMs = captureToDecisionLatencyMs(
                decisionTimestampNanos = analysisFinishedAt,
                frameTimestampNanos = frameTimestampNanos,
            )
            val devicePerformance = devicePerformanceSampler.sampleIfDue(
                (analysisFinishedAt / NANOS_PER_MILLISECOND).toLong(),
            )
            framesAnalyzed += 1

            val state = CameraPreviewState(
                status = CameraPreviewStatus.ACTIVE,
                captureFps = captureFps,
                analyzedFps = analyzedFps,
                rotationDegrees = rotationDegrees,
                frameWidth = dimensions.width,
                frameHeight = dimensions.height,
                analysisLatencyMs = latencyMs,
                decisionLatencyMs = decisionLatencyMs,
                framesAnalyzed = framesAnalyzed,
                estimatedSkippedFrames = estimatedSkippedFrames,
                devicePerformance = devicePerformance,
                faceDetected = detection?.landmarks?.isNotEmpty() == true,
                landmarks = detection?.landmarks.orEmpty(),
                featureMetrics = featureMetrics,
                temporalObservation = temporalObservation,
                headPose = headPose,
                distractionObservation = distractionObservation,
                drowsinessObservation = drowsinessObservation,
                riskAssessment = riskAssessment,
                alertDecision = alertDecision,
                alertDisplay = alertDisplay,
                featureError = featureError,
                headPoseError = headPoseError,
                alertOutputError = alertOutputError,
                landmarkInferenceLatencyMs = detection?.inferenceLatencyMs,
                landmarkError = landmarkError,
            )

            if (devicePerformance.sequence > lastPerformanceSequenceLogged) {
                lastPerformanceSequenceLogged = devicePerformance.sequence
                Log.i(
                    PERFORMANCE_TAG,
                    "sample=${devicePerformance.sequence} " +
                        "capture_fps=$captureFps analyzed_fps=$analyzedFps " +
                        "inference_ms=${detection?.inferenceLatencyMs} " +
                        "processing_ms=$latencyMs decision_ms=$decisionLatencyMs " +
                        "pss_mb=${devicePerformance.totalPssMb} " +
                        "native_heap_mb=${devicePerformance.nativeHeapMb} " +
                        "cpu_pct=${devicePerformance.processCpuPercent} " +
                        "battery_pct=${devicePerformance.batteryPercent} " +
                        "battery_current_ma=${devicePerformance.batteryCurrentMa} " +
                        "charging=${devicePerformance.charging} " +
                        "thermal=${devicePerformance.thermalStatus} " +
                        "skipped_estimate=$estimatedSkippedFrames " +
                        "frames_analyzed=$framesAnalyzed " +
                        "risk=${riskAssessment.riskState} alert=L${alertDecision.level.value}",
                )
            }

            // ImageProxy must always close, including after future inference errors.
            image.close()

            try {
                onObservationAnalyzed(
                    state,
                    (analysisFinishedAt / NANOS_PER_MILLISECOND).toLong(),
                    (frameTimestampNanos / NANOS_PER_MILLISECOND).toLong(),
                )
            } catch (error: RuntimeException) {
                // Recording is optional and must never interrupt driver monitoring.
                Log.e(TAG, "Could not enqueue the optional recording observation", error)
            }

            if (analysisFinishedAt - lastPublishedAtNanos >= UI_UPDATE_INTERVAL_NANOS) {
                lastPublishedAtNanos = analysisFinishedAt
                if (sourceTransform == null) {
                    publish(state)
                } else {
                    publishAnalyzedFrame(state, sourceTransform)
                }
            }
        }
    }

    /** Maps landmarks using CameraX's real crop, rotation, scale, and mirror transform. */
    private fun publishAnalyzedFrame(
        state: CameraPreviewState,
        sourceTransform: OutputTransform,
    ) {
        mainExecutor.execute {
            if (closed.get()) return@execute

            val targetTransform = previewView.outputTransform
            if (targetTransform == null || state.landmarks.isEmpty()) {
                onStateChanged(state)
                return@execute
            }

            try {
                val coordinates = normalizedLandmarksToPixelCoordinates(
                    landmarks = state.landmarks,
                    imageWidth = state.frameWidth,
                    imageHeight = state.frameHeight,
                )
                CoordinateTransform(sourceTransform, targetTransform).mapPoints(coordinates)
                onStateChanged(
                    state.copy(
                        previewLandmarks = pixelCoordinatesToPreviewPoints(coordinates),
                    ),
                )
            } catch (error: RuntimeException) {
                Log.e(TAG, "Could not align landmarks with CameraX preview", error)
                onStateChanged(
                    state.copy(
                        landmarkError = "Preview coordinate alignment failed",
                    ),
                )
            }
        }
    }

    private fun reportError(message: String, error: Throwable? = null) {
        alertSignalEmitter.cancel()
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

        lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        boundCamera?.cameraInfo?.cameraState?.removeObserver(cameraStateObserver)
        alertSignalEmitter.cancel()
        analysisUseCase?.clearAnalyzer()
        val preview = previewUseCase
        val analysis = analysisUseCase
        if (preview != null && analysis != null) {
            cameraProvider?.unbind(preview, analysis)
        }
        boundCamera = null
        analysisExecutor.execute {
            faceLandmarkerProcessor.close()
            alertSignalEmitter.close()
        }
        analysisExecutor.shutdown()
        Log.i(TAG, "Camera preview controller closed")
    }

    private companion object {
        const val TAG = "DmsCamera"
        const val TARGET_WIDTH = 1280
        const val TARGET_HEIGHT = 720
        const val NOMINAL_CAMERA_FPS = 30.0
        const val NANOS_PER_MILLISECOND = 1_000_000.0
        const val NANOS_PER_SECOND = 1_000_000_000.0
        const val UI_UPDATE_INTERVAL_NANOS = 66_666_667L
        const val PERFORMANCE_TAG = "DmsPerformance"
    }
}
