package com.example.dms.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.dms.camera.CameraPreviewState
import com.example.dms.recording.AndroidRecordingController
import com.example.dms.recording.RecordingPhase
import com.example.dms.recording.RecordingUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal enum class DmsDisplayMode {
    DRIVER,
    DEVELOPER,
}

internal data class DmsUiState(
    val monitoringStatus: MonitoringStatus = MonitoringStatus.STOPPED,
    val stopMonitoringPending: Boolean = false,
    val monitoringMessage: String? = null,
    val cameraControllerGeneration: Int = 0,
    val displayMode: DmsDisplayMode = DmsDisplayMode.DRIVER,
    val subjectId: String = "Driver_01",
    val camera: CameraPreviewState = CameraPreviewState(),
    val recording: RecordingUiState = RecordingUiState(),
    val recordingElapsedMs: Long = 0,
) {
    val monitoringEngaged: Boolean
        get() = monitoringStatus == MonitoringStatus.STARTING ||
            monitoringStatus == MonitoringStatus.ACTIVE

    val monitoringActive: Boolean
        get() = monitoringStatus == MonitoringStatus.ACTIVE
}

/** Coordinates UI intent without owning CameraX, detection, risk, or logging algorithms. */
internal class DmsViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(DmsUiState())
    val state: StateFlow<DmsUiState> = mutableState.asStateFlow()
    private val lifecycleCoordinator = DmsLifecycleCoordinator()

    private val recordingController: AndroidRecordingController

    init {
        recordingController = AndroidRecordingController(
            application,
            ::onRecordingStateChanged,
        )
        viewModelScope.launch {
            while (isActive) {
                val recording = mutableState.value.recording
                val elapsed = if (
                    recording.phase == RecordingPhase.RECORDING &&
                    recording.startedAtMonotonicMs != null
                ) {
                    (SystemClock.elapsedRealtime() - recording.startedAtMonotonicMs)
                        .coerceAtLeast(0)
                } else {
                    0L
                }
                mutableState.update { current ->
                    if (current.recordingElapsedMs == elapsed) current else {
                        current.copy(recordingElapsedMs = elapsed)
                    }
                }
                delay(RECORDING_TIMER_UPDATE_MILLIS)
            }
        }
    }

    fun setDisplayMode(mode: DmsDisplayMode) {
        mutableState.update { it.copy(displayMode = mode) }
    }

    fun setSubjectId(subjectId: String) {
        mutableState.update { it.copy(subjectId = subjectId.take(MAX_SUBJECT_INPUT_LENGTH)) }
    }

    fun startMonitoring() {
        val transition = lifecycleCoordinator.startMonitoring()
        publishControlTransition(transition)
        execute(transition.command)
    }

    fun stopMonitoring() {
        val transition = lifecycleCoordinator.requestStopMonitoring(
            mutableState.value.recording.phase,
        )
        publishControlTransition(transition)
        execute(transition.command)
    }

    fun onHostStarted(cameraPermissionGranted: Boolean) {
        val transition = lifecycleCoordinator.onHostStarted(
            permissionGranted = cameraPermissionGranted,
            recordingPhase = mutableState.value.recording.phase,
        )
        publishControlTransition(transition)
        execute(transition.command)
    }

    fun onHostStopped(changingConfigurations: Boolean) {
        val transition = lifecycleCoordinator.onHostStopped(
            recordingPhase = mutableState.value.recording.phase,
            changingConfigurations = changingConfigurations,
        )
        publishControlTransition(transition)
        execute(transition.command)
    }

    fun onCameraPermissionChanged(granted: Boolean) {
        val transition = lifecycleCoordinator.onCameraPermissionChanged(
            granted = granted,
            recordingPhase = mutableState.value.recording.phase,
        )
        publishControlTransition(transition)
        execute(transition.command)
    }

    fun onCameraStateChanged(camera: CameraPreviewState) {
        val transition = lifecycleCoordinator.onCameraStatus(
            status = camera.status,
            recordingPhase = mutableState.value.recording.phase,
        )
        mutableState.update { current ->
            if (
                transition.state.monitoringStatus == MonitoringStatus.STOPPED ||
                transition.clearCameraState
            ) {
                current
            } else {
                current.copy(
                    monitoringStatus = transition.state.monitoringStatus,
                    stopMonitoringPending = transition.state.stopMonitoringPending,
                    monitoringMessage = camera.errorMessage
                        ?: transition.state.statusMessage,
                    camera = camera,
                )
            }
        }
        execute(transition.command)
    }

    fun onObservationAnalyzed(
        camera: CameraPreviewState,
        monotonicTimestampMs: Long,
        frameTimestampMs: Long,
    ) {
        recordingController.record(camera, monotonicTimestampMs, frameTimestampMs)
    }

    fun startRecording() {
        val current = mutableState.value
        if (!current.monitoringActive || current.stopMonitoringPending) return
        recordingController.start(current.subjectId, current.camera)
    }

    fun stopRecording() = recordingController.stop()

    fun selectOlderExportSession() = recordingController.selectOlderExportSession()

    fun selectNewerExportSession() = recordingController.selectNewerExportSession()

    fun exportSelected(destination: Uri) = recordingController.exportSelected(destination)

    private fun onRecordingStateChanged(recording: RecordingUiState) {
        val transition = lifecycleCoordinator.onRecordingPhaseChanged(recording.phase)
        mutableState.update { current ->
            current.copy(
                monitoringStatus = transition.state.monitoringStatus,
                stopMonitoringPending = transition.state.stopMonitoringPending,
                monitoringMessage = transition.state.statusMessage,
                cameraControllerGeneration = current.cameraControllerGeneration +
                    if (transition.restartCameraController) 1 else 0,
                camera = cameraStateForTransition(current.camera, transition),
                recording = recording,
            )
        }
        execute(transition.command)
    }

    private fun publishControlTransition(transition: LifecycleTransition) {
        mutableState.update { current ->
            current.copy(
                monitoringStatus = transition.state.monitoringStatus,
                stopMonitoringPending = transition.state.stopMonitoringPending,
                monitoringMessage = transition.state.statusMessage,
                cameraControllerGeneration = current.cameraControllerGeneration +
                    if (transition.restartCameraController) 1 else 0,
                camera = cameraStateForTransition(current.camera, transition),
            )
        }
    }

    private fun cameraStateForTransition(
        current: CameraPreviewState,
        transition: LifecycleTransition,
    ): CameraPreviewState {
        if (!transition.clearCameraState) return current
        return if (transition.state.monitoringStatus == MonitoringStatus.ERROR) {
            CameraPreviewState(
                status = com.example.dms.camera.CameraPreviewStatus.ERROR,
                errorMessage = transition.state.statusMessage,
            )
        } else {
            CameraPreviewState()
        }
    }

    private fun execute(command: LifecycleCommand) {
        if (command == LifecycleCommand.STOP_RECORDING) recordingController.stop()
    }

    override fun onCleared() {
        recordingController.close()
        super.onCleared()
    }

    private companion object {
        const val RECORDING_TIMER_UPDATE_MILLIS = 250L
        const val MAX_SUBJECT_INPUT_LENGTH = 128
    }
}
