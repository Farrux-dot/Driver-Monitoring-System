package com.example.dms.ui

import com.example.dms.camera.CameraPreviewStatus
import com.example.dms.recording.RecordingPhase

internal enum class MonitoringStatus {
    STOPPED,
    STARTING,
    ACTIVE,
    ERROR,
}

internal enum class LifecycleCommand {
    NONE,
    STOP_RECORDING,
}

internal data class DmsControlState(
    val monitoringStatus: MonitoringStatus = MonitoringStatus.STOPPED,
    val stopMonitoringPending: Boolean = false,
    val statusMessage: String? = null,
) {
    val monitoringEngaged: Boolean
        get() = monitoringStatus == MonitoringStatus.STARTING ||
            monitoringStatus == MonitoringStatus.ACTIVE

    val monitoringActive: Boolean
        get() = monitoringStatus == MonitoringStatus.ACTIVE
}

internal data class LifecycleTransition(
    val state: DmsControlState,
    val command: LifecycleCommand = LifecycleCommand.NONE,
    val restartCameraController: Boolean = false,
    val clearCameraState: Boolean = false,
)

/**
 * Pure state machine separating user monitoring intent, host lifecycle, camera
 * permission, and optional recording finalization.
 *
 * A configuration change recreates only the camera/UI controller and preserves
 * an active research session. A true background or permission interruption
 * closes monitoring and safely finalizes a recording before an optional resume.
 */
internal class DmsLifecycleCoordinator {
    var state: DmsControlState = DmsControlState()
        private set

    private var monitoringRequested = true
    private var hostForeground = false
    private var cameraPermissionGranted = true
    private var pendingFinalStatus = MonitoringStatus.STOPPED
    private var restartAfterPendingStop = false

    fun startMonitoring(): LifecycleTransition {
        monitoringRequested = true
        if (!hostForeground) {
            state = DmsControlState(
                monitoringStatus = MonitoringStatus.STOPPED,
                statusMessage = BACKGROUND_MESSAGE,
            )
            return LifecycleTransition(state, clearCameraState = true)
        }
        if (!cameraPermissionGranted) return permissionError(RecordingPhase.IDLE)
        if (state.stopMonitoringPending) {
            restartAfterPendingStop = true
            return LifecycleTransition(state)
        }
        if (state.monitoringEngaged) return LifecycleTransition(state)
        return startCamera()
    }

    fun onCameraStatus(
        status: CameraPreviewStatus,
        recordingPhase: RecordingPhase,
    ): LifecycleTransition {
        if (!hostForeground || !monitoringRequested || state.stopMonitoringPending) {
            return LifecycleTransition(state)
        }
        if (status == CameraPreviewStatus.ERROR) {
            pendingFinalStatus = MonitoringStatus.ERROR
            restartAfterPendingStop = false
            val recordingActive = recordingPhase != RecordingPhase.IDLE
            state = DmsControlState(
                monitoringStatus = MonitoringStatus.ERROR,
                stopMonitoringPending = recordingActive,
                statusMessage = CAMERA_ERROR_MESSAGE,
            )
            return LifecycleTransition(
                state = state,
                command = stopRecordingCommand(recordingPhase),
            )
        }
        state = DmsControlState(
            monitoringStatus = when (status) {
                CameraPreviewStatus.STARTING -> MonitoringStatus.STARTING
                CameraPreviewStatus.ACTIVE -> MonitoringStatus.ACTIVE
                CameraPreviewStatus.ERROR -> error("Handled above")
            },
        )
        return LifecycleTransition(state)
    }

    fun requestStopMonitoring(recordingPhase: RecordingPhase): LifecycleTransition {
        monitoringRequested = false
        restartAfterPendingStop = false
        pendingFinalStatus = MonitoringStatus.STOPPED
        if (state.monitoringStatus == MonitoringStatus.STOPPED && !state.stopMonitoringPending) {
            return LifecycleTransition(state)
        }
        if (recordingPhase == RecordingPhase.IDLE) {
            state = DmsControlState(monitoringStatus = MonitoringStatus.STOPPED)
            return LifecycleTransition(state, clearCameraState = true)
        }
        state = state.copy(
            stopMonitoringPending = true,
            statusMessage = "Finalizing recording before monitoring stops.",
        )
        return LifecycleTransition(state, command = stopRecordingCommand(recordingPhase))
    }

    fun onHostStarted(
        permissionGranted: Boolean,
        recordingPhase: RecordingPhase,
    ): LifecycleTransition {
        val wasForeground = hostForeground
        hostForeground = true
        cameraPermissionGranted = permissionGranted
        if (!permissionGranted) return permissionError(recordingPhase)
        if (wasForeground) return LifecycleTransition(state)
        if (!monitoringRequested) {
            state = DmsControlState(monitoringStatus = MonitoringStatus.STOPPED)
            return LifecycleTransition(state, clearCameraState = true)
        }
        if (state.stopMonitoringPending) {
            restartAfterPendingStop = true
            return LifecycleTransition(state)
        }
        return startCamera()
    }

    fun onHostStopped(
        recordingPhase: RecordingPhase,
        changingConfigurations: Boolean,
    ): LifecycleTransition {
        hostForeground = false
        if (changingConfigurations) {
            state = state.copy(
                monitoringStatus = MonitoringStatus.STOPPED,
                statusMessage = "Recreating camera after screen rotation.",
            )
            return LifecycleTransition(state, clearCameraState = true)
        }

        restartAfterPendingStop = false
        pendingFinalStatus = MonitoringStatus.STOPPED
        val recordingActive = recordingPhase != RecordingPhase.IDLE
        state = DmsControlState(
            monitoringStatus = MonitoringStatus.STOPPED,
            stopMonitoringPending = recordingActive,
            statusMessage = BACKGROUND_MESSAGE,
        )
        return LifecycleTransition(
            state = state,
            command = stopRecordingCommand(recordingPhase),
            clearCameraState = true,
        )
    }

    fun onCameraPermissionChanged(
        granted: Boolean,
        recordingPhase: RecordingPhase,
    ): LifecycleTransition {
        if (cameraPermissionGranted == granted) return LifecycleTransition(state)
        cameraPermissionGranted = granted
        if (!granted) {
            pendingFinalStatus = MonitoringStatus.ERROR
            restartAfterPendingStop = false
            val recordingActive = recordingPhase != RecordingPhase.IDLE
            state = DmsControlState(
                monitoringStatus = MonitoringStatus.ERROR,
                stopMonitoringPending = recordingActive,
                statusMessage = PERMISSION_ERROR_MESSAGE,
            )
            return LifecycleTransition(
                state = state,
                command = stopRecordingCommand(recordingPhase),
                clearCameraState = true,
            )
        }

        if (!monitoringRequested || !hostForeground) {
            state = DmsControlState(monitoringStatus = MonitoringStatus.STOPPED)
            return LifecycleTransition(state, clearCameraState = true)
        }
        if (state.stopMonitoringPending) {
            restartAfterPendingStop = true
            return LifecycleTransition(state)
        }
        return startCamera()
    }

    fun onRecordingPhaseChanged(recordingPhase: RecordingPhase): LifecycleTransition {
        if (!state.stopMonitoringPending) return LifecycleTransition(state)
        return when (recordingPhase) {
            RecordingPhase.IDLE -> completePendingStop()
            RecordingPhase.RECORDING -> LifecycleTransition(
                state,
                command = LifecycleCommand.STOP_RECORDING,
            )
            RecordingPhase.STARTING,
            RecordingPhase.STOPPING,
            -> LifecycleTransition(state)
        }
    }

    private fun completePendingStop(): LifecycleTransition {
        val shouldRestart = restartAfterPendingStop && monitoringRequested &&
            hostForeground && cameraPermissionGranted
        restartAfterPendingStop = false
        if (shouldRestart) return startCamera()

        state = DmsControlState(
            monitoringStatus = pendingFinalStatus,
            statusMessage = when (pendingFinalStatus) {
                MonitoringStatus.ERROR -> PERMISSION_ERROR_MESSAGE
                MonitoringStatus.STOPPED -> if (!hostForeground) BACKGROUND_MESSAGE else null
                else -> null
            },
        )
        return LifecycleTransition(state, clearCameraState = true)
    }

    private fun startCamera(): LifecycleTransition {
        state = DmsControlState(monitoringStatus = MonitoringStatus.STARTING)
        return LifecycleTransition(
            state = state,
            restartCameraController = true,
            clearCameraState = true,
        )
    }

    private fun permissionError(recordingPhase: RecordingPhase): LifecycleTransition {
        val recordingActive = recordingPhase != RecordingPhase.IDLE
        pendingFinalStatus = MonitoringStatus.ERROR
        state = DmsControlState(
            monitoringStatus = MonitoringStatus.ERROR,
            stopMonitoringPending = recordingActive,
            statusMessage = PERMISSION_ERROR_MESSAGE,
        )
        return LifecycleTransition(
            state = state,
            command = stopRecordingCommand(recordingPhase),
            clearCameraState = true,
        )
    }

    private fun stopRecordingCommand(phase: RecordingPhase): LifecycleCommand =
        if (phase == RecordingPhase.RECORDING) {
            LifecycleCommand.STOP_RECORDING
        } else {
            LifecycleCommand.NONE
        }

    private companion object {
        const val BACKGROUND_MESSAGE =
            "Monitoring is stopped while the app is not visible."
        const val PERMISSION_ERROR_MESSAGE =
            "Camera permission is unavailable. Recording and monitoring are stopped."
        const val CAMERA_ERROR_MESSAGE =
            "The front camera became unavailable. Retry monitoring when it is available."
    }
}
