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
    val monitoringStatus: MonitoringStatus = MonitoringStatus.STARTING,
    val stopMonitoringPending: Boolean = false,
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
)

/**
 * Pure state machine keeping camera monitoring and optional recording separate.
 *
 * Recording can stop without touching monitoring. A monitoring stop waits for
 * an active or in-flight recording to reach IDLE before releasing CameraX.
 */
internal class DmsLifecycleCoordinator(
    initialState: DmsControlState = DmsControlState(),
) {
    var state: DmsControlState = initialState
        private set

    fun startMonitoring(): LifecycleTransition {
        if (!state.stopMonitoringPending) {
            state = state.copy(monitoringStatus = MonitoringStatus.STARTING)
        }
        return LifecycleTransition(state)
    }

    fun onCameraStatus(status: CameraPreviewStatus): LifecycleTransition {
        if (state.monitoringStatus == MonitoringStatus.STOPPED) {
            return LifecycleTransition(state)
        }
        state = state.copy(
            monitoringStatus = when (status) {
                CameraPreviewStatus.STARTING -> MonitoringStatus.STARTING
                CameraPreviewStatus.ACTIVE -> MonitoringStatus.ACTIVE
                CameraPreviewStatus.ERROR -> MonitoringStatus.ERROR
            },
        )
        return LifecycleTransition(state)
    }

    fun requestStopMonitoring(recordingPhase: RecordingPhase): LifecycleTransition {
        if (state.monitoringStatus == MonitoringStatus.STOPPED) {
            return LifecycleTransition(state)
        }
        if (recordingPhase == RecordingPhase.IDLE) {
            state = DmsControlState(monitoringStatus = MonitoringStatus.STOPPED)
            return LifecycleTransition(state)
        }
        state = state.copy(stopMonitoringPending = true)
        return LifecycleTransition(
            state,
            command = if (recordingPhase == RecordingPhase.RECORDING) {
                LifecycleCommand.STOP_RECORDING
            } else {
                LifecycleCommand.NONE
            },
        )
    }

    fun onRecordingPhaseChanged(recordingPhase: RecordingPhase): LifecycleTransition {
        if (!state.stopMonitoringPending) return LifecycleTransition(state)
        return when (recordingPhase) {
            RecordingPhase.IDLE -> {
                state = DmsControlState(monitoringStatus = MonitoringStatus.STOPPED)
                LifecycleTransition(state)
            }
            RecordingPhase.RECORDING -> LifecycleTransition(
                state,
                command = LifecycleCommand.STOP_RECORDING,
            )
            RecordingPhase.STARTING,
            RecordingPhase.STOPPING,
            -> LifecycleTransition(state)
        }
    }
}
