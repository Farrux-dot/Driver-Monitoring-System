package com.example.dms.recording

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import com.example.dms.camera.CameraPreviewState
import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.CameraMetadataV1
import com.example.dms.core.contracts.DeviceMetadataV1
import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.EyeObservationV1
import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.HeadAttentionObservationV1
import com.example.dms.core.contracts.ModelMetadataV1
import com.example.dms.core.contracts.MouthObservationV1
import com.example.dms.core.contracts.MouthState
import com.example.dms.core.contracts.PerformanceObservationV1
import com.example.dms.core.contracts.RiskState
import com.example.dms.core.contracts.ValidityV1
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal enum class RecordingPhase {
    IDLE,
    STARTING,
    RECORDING,
    STOPPING,
}

internal data class RecordingUiState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val activeSession: CompletedRecordingSession? = null,
    val savedSessions: List<CompletedRecordingSession> = emptyList(),
    val selectedExportIndex: Int = 0,
    val startedAtMonotonicMs: Long? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val selectedExportSession: CompletedRecordingSession?
        get() = savedSessions.getOrNull(selectedExportIndex)
}

/** Keeps session file I/O off the camera-analysis and Compose UI threads. */
internal class AndroidRecordingController(
    context: Context,
    private val onStateChanged: (RecordingUiState) -> Unit,
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val mainExecutor = androidx.core.content.ContextCompat.getMainExecutor(appContext)
    private val writerExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dms-session-writer")
    }
    private val acceptingObservations = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val stateLock = Any()
    private val store = JsonlSessionStore(
        logDirectory = sessionLogDirectory(appContext),
        environment = RecordingEnvironment(
            appVersion = appVersion(appContext),
            device = DeviceMetadataV1(
                deviceModel = listOf(Build.MANUFACTURER, Build.MODEL)
                    .filter(String::isNotBlank)
                    .joinToString(" "),
                osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                deviceIdHash = null,
            ),
            model = ModelMetadataV1(
                assetId = MODEL_ASSET_ID,
                sha256 = MODEL_SHA256,
            ),
        ),
    )
    private var state = RecordingUiState(
        savedSessions = store.completedSessions(),
        statusMessage = store.recoveredInterruptedSessionCount.takeIf { it > 0 }?.let { count ->
            "Recovered $count interrupted session ${if (count == 1) "file" else "files"}."
        },
    )

    init {
        publish(state)
    }

    fun start(subjectId: String, cameraState: CameraPreviewState) {
        val startingState = synchronized(stateLock) {
            if (closed.get()) return
            if (state.phase != RecordingPhase.IDLE) {
                state = state.copy(errorMessage = "A recording operation is already active.")
                return@synchronized state
            }
            state = state.copy(
                phase = RecordingPhase.STARTING,
                statusMessage = "Starting recording…",
                errorMessage = null,
            )
            state
        }
        publish(startingState)
        if (startingState.phase != RecordingPhase.STARTING) return

        val startedAt = SystemClock.elapsedRealtime()
        val camera = CameraMetadataV1(
            lensFacing = "front",
            resolutionWidth = cameraState.frameWidth.takeIf { it > 0 },
            resolutionHeight = cameraState.frameHeight.takeIf { it > 0 },
        )
        val initialBlinkCount = cameraState.temporalObservation?.eye?.blinkCount ?: 0
        val initialYawnCount = cameraState.temporalObservation?.yawn?.yawnCount ?: 0
        writerExecutor.execute {
            try {
                val session = store.start(
                    subjectId = subjectId,
                    camera = camera,
                    startedAtMonotonicMs = startedAt,
                    initialBlinkCount = initialBlinkCount,
                    initialYawnCount = initialYawnCount,
                )
                if (closed.get()) {
                    store.stop()
                    return@execute
                }
                acceptingObservations.set(true)
                updateState {
                    it.copy(
                        phase = RecordingPhase.RECORDING,
                        activeSession = session,
                        startedAtMonotonicMs = startedAt,
                        statusMessage = "Recording ${session.sessionId}",
                        errorMessage = null,
                    )
                }
            } catch (error: Exception) {
                acceptingObservations.set(false)
                updateState {
                    it.copy(
                        phase = RecordingPhase.IDLE,
                        activeSession = null,
                        startedAtMonotonicMs = null,
                        statusMessage = null,
                        errorMessage = error.message ?: "Could not start recording.",
                    )
                }
            }
        }
    }

    fun record(
        cameraState: CameraPreviewState,
        monotonicTimestampMs: Long,
        frameTimestampMs: Long,
    ) {
        if (!acceptingObservations.get() || closed.get()) return
        val snapshot = cameraState.toRecordingSnapshot(monotonicTimestampMs, frameTimestampMs)
        writerExecutor.execute {
            try {
                store.record(snapshot)
            } catch (error: Exception) {
                acceptingObservations.set(false)
                updateState {
                    it.copy(
                        phase = RecordingPhase.IDLE,
                        activeSession = null,
                        startedAtMonotonicMs = null,
                        statusMessage = null,
                        errorMessage = error.message ?: "Recording stopped because storage failed.",
                    )
                }
            }
        }
    }

    fun stop() {
        val stoppingState = synchronized(stateLock) {
            if (state.phase != RecordingPhase.RECORDING) {
                state = state.copy(errorMessage = "No recording session is active.")
                return@synchronized state
            }
            acceptingObservations.set(false)
            state = state.copy(
                phase = RecordingPhase.STOPPING,
                statusMessage = "Saving session…",
                errorMessage = null,
            )
            state
        }
        publish(stoppingState)
        if (stoppingState.phase != RecordingPhase.STOPPING) return

        writerExecutor.execute {
            try {
                val completed = store.stop()
                updateState {
                    val saved = if (completed == null) {
                        it.savedSessions
                    } else {
                        listOf(completed) + it.savedSessions.filterNot { prior ->
                            prior.sessionId == completed.sessionId
                        }
                    }
                    it.copy(
                        phase = RecordingPhase.IDLE,
                        activeSession = null,
                        savedSessions = saved,
                        selectedExportIndex = 0,
                        startedAtMonotonicMs = null,
                        statusMessage = completed?.let { session ->
                            "Saved ${session.file.name} (${session.observationCount} observations)"
                        },
                        errorMessage = null,
                    )
                }
            } catch (error: Exception) {
                updateState {
                    it.copy(
                        phase = RecordingPhase.IDLE,
                        activeSession = null,
                        startedAtMonotonicMs = null,
                        statusMessage = null,
                        errorMessage = error.message ?: "Could not finalize recording.",
                    )
                }
            }
        }
    }

    fun selectOlderExportSession() {
        updateState {
            it.copy(
                selectedExportIndex = (it.selectedExportIndex + 1)
                    .coerceAtMost((it.savedSessions.size - 1).coerceAtLeast(0)),
                errorMessage = null,
            )
        }
    }

    fun selectNewerExportSession() {
        updateState {
            it.copy(
                selectedExportIndex = (it.selectedExportIndex - 1).coerceAtLeast(0),
                errorMessage = null,
            )
        }
    }

    fun exportSelected(destination: Uri) {
        val session = synchronized(stateLock) { state.selectedExportSession }
        if (session == null) {
            updateState { it.copy(errorMessage = "There is no completed recording to export.") }
            return
        }
        writerExecutor.execute {
            try {
                val output = appContext.contentResolver.openOutputStream(destination, "wt")
                    ?: throw RecordingStorageException("The selected export destination is unavailable.")
                store.export(session, output)
                updateState {
                    it.copy(
                        statusMessage = "Exported ${session.file.name}",
                        errorMessage = null,
                    )
                }
            } catch (error: Exception) {
                updateState {
                    it.copy(errorMessage = error.message ?: "Could not export the session log.")
                }
            }
        }
    }

    private fun updateState(transform: (RecordingUiState) -> RecordingUiState) {
        val updated = synchronized(stateLock) {
            state = transform(state)
            state
        }
        publish(updated)
    }

    private fun publish(value: RecordingUiState) {
        mainExecutor.execute {
            if (!closed.get()) onStateChanged(value)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        acceptingObservations.set(false)
        writerExecutor.execute { runCatching { store.stop() } }
        writerExecutor.shutdown()
    }

    private companion object {
        const val MODEL_ASSET_ID = "face_landmarker/float16/1"
        const val MODEL_SHA256 =
            "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff"
    }
}

private fun CameraPreviewState.toRecordingSnapshot(
    monotonicTimestampMs: Long,
    frameTimestampMs: Long,
): RecordingObservationSnapshot {
    val temporal = temporalObservation
    val features = featureMetrics
    val distraction = distractionObservation
    val drowsiness = drowsinessObservation
    val risk = riskAssessment
    val alert = alertDecision
    val eyesValid = features?.eyes != null && temporal?.eye?.eyeState != EyeState.UNKNOWN
    val mouthValid = features?.mouth != null && temporal?.yawn?.mouthState != MouthState.UNKNOWN

    return RecordingObservationSnapshot(
        monotonicTimestampMs = monotonicTimestampMs,
        frameTimestampMs = frameTimestampMs,
        validity = ValidityV1(
            faceDetected = faceDetected,
            landmarksValid = faceDetected && landmarkError == null,
            eyesValid = eyesValid,
            mouthValid = mouthValid,
            headPoseValid = headPose != null,
        ),
        eye = EyeObservationV1(
            leftEar = features?.eyes?.leftEar,
            rightEar = features?.eyes?.rightEar,
            ear = features?.eyes?.averageEar,
            eyeState = temporal?.eye?.eyeState ?: EyeState.UNKNOWN,
            eyeClosureDurationSeconds = temporal?.eye?.eyeClosureDurationSeconds ?: 0.0,
            blinkCount = temporal?.eye?.blinkCount ?: 0,
            perclos = temporal?.perclos?.perclos,
            perclosWindowSeconds = PERCLOS_WINDOW_SECONDS,
        ),
        mouth = MouthObservationV1(
            mor = features?.mouth?.openingRatio,
            mouthState = temporal?.yawn?.mouthState ?: MouthState.UNKNOWN,
            yawnDurationSeconds = temporal?.yawn?.mouthOpenDurationSeconds ?: 0.0,
            yawnCount = temporal?.yawn?.yawnCount ?: 0,
        ),
        headAttention = HeadAttentionObservationV1(
            headYawDegrees = headPose?.yawDegrees,
            headPitchDegrees = headPose?.pitchDegrees,
            headRollDegrees = headPose?.rollDegrees,
            attentionState = distraction?.attentionState ?: AttentionState.POSE_UNAVAILABLE,
            lookingAwayDurationSeconds = distraction?.lookingAwayDurationSeconds ?: 0.0,
            faceAbsentDurationSeconds = distraction?.faceAbsentDurationSeconds ?: 0.0,
        ),
        drowsinessScore = drowsiness?.score,
        drowsinessState = drowsiness?.state ?: DrowsinessState.INSUFFICIENT_DATA,
        riskState = risk?.riskState ?: RiskState.MONITORING_LIMITED,
        riskReasons = risk?.reasons ?: listOf("recording_observation_unavailable"),
        alertLevel = alert?.level?.value ?: 0,
        alertAudioEmitted = alert?.emitAudio == true,
        performance = PerformanceObservationV1(
            captureFps = captureFps.takeIf { it > 0.0 },
            analyzedFps = analyzedFps.takeIf { it > 0.0 },
            endToEndLatencyMs = decisionLatencyMs
                ?: analysisLatencyMs.takeIf { it >= 0.0 },
            inferenceLatencyMs = landmarkInferenceLatencyMs,
            // CameraX does not expose an authoritative KEEP_ONLY_LATEST
            // discard counter; this is a documented timestamp-gap estimate.
            droppedOrSkippedFrames = estimatedSkippedFrames,
        ),
    )
}

private fun sessionLogDirectory(context: Context): File {
    val documents = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        ?: context.filesDir
    return File(documents, "dms_sessions")
}

private fun appVersion(context: Context): String {
    val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    return packageInfo.versionName ?: "unknown"
}

private const val PERCLOS_WINDOW_SECONDS = 60.0
