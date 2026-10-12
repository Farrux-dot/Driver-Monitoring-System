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
    val monitoringActive: Boolean = true,
    val displayMode: DmsDisplayMode = DmsDisplayMode.DRIVER,
    val subjectId: String = "Driver_01",
    val camera: CameraPreviewState = CameraPreviewState(),
    val recording: RecordingUiState = RecordingUiState(),
    val recordingElapsedMs: Long = 0,
)

/** Coordinates UI intent without owning CameraX, detection, risk, or logging algorithms. */
internal class DmsViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(DmsUiState())
    val state: StateFlow<DmsUiState> = mutableState.asStateFlow()

    private val recordingController = AndroidRecordingController(application) { recording ->
        mutableState.update { current -> current.copy(recording = recording) }
    }

    init {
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
        mutableState.update {
            if (it.monitoringActive) it else {
                it.copy(monitoringActive = true, camera = CameraPreviewState())
            }
        }
    }

    fun stopMonitoring() {
        mutableState.update {
            if (!it.monitoringActive) it else {
                it.copy(monitoringActive = false, camera = CameraPreviewState())
            }
        }
    }

    fun onCameraStateChanged(camera: CameraPreviewState) {
        mutableState.update { current ->
            if (current.monitoringActive) current.copy(camera = camera) else current
        }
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
        if (!current.monitoringActive) return
        recordingController.start(current.subjectId, current.camera)
    }

    fun stopRecording() = recordingController.stop()

    fun selectOlderExportSession() = recordingController.selectOlderExportSession()

    fun selectNewerExportSession() = recordingController.selectNewerExportSession()

    fun exportSelected(destination: Uri) = recordingController.exportSelected(destination)

    override fun onCleared() {
        recordingController.close()
        super.onCleared()
    }

    private companion object {
        const val RECORDING_TIMER_UPDATE_MILLIS = 250L
        const val MAX_SUBJECT_INPUT_LENGTH = 128
    }
}
