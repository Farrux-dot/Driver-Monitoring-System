package com.example.dms.ui

import com.example.dms.camera.CameraPreviewStatus
import com.example.dms.recording.RecordingPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DmsLifecycleCoordinatorTest {
    @Test
    fun stoppingRecordingDoesNotChangeActiveMonitoring() {
        val coordinator = activeCoordinator()

        val recordingStopped = coordinator.onRecordingPhaseChanged(RecordingPhase.IDLE)

        assertEquals(MonitoringStatus.ACTIVE, recordingStopped.state.monitoringStatus)
        assertEquals(LifecycleCommand.NONE, recordingStopped.command)
        assertFalse(recordingStopped.state.stopMonitoringPending)
    }

    @Test
    fun stoppingMonitoringFinalizesRecordingBeforeCameraShutdown() {
        val coordinator = activeCoordinator()

        val requested = coordinator.requestStopMonitoring(RecordingPhase.RECORDING)
        assertEquals(MonitoringStatus.ACTIVE, requested.state.monitoringStatus)
        assertTrue(requested.state.stopMonitoringPending)
        assertEquals(LifecycleCommand.STOP_RECORDING, requested.command)

        val saving = coordinator.onRecordingPhaseChanged(RecordingPhase.STOPPING)
        assertEquals(MonitoringStatus.ACTIVE, saving.state.monitoringStatus)

        val finalized = coordinator.onRecordingPhaseChanged(RecordingPhase.IDLE)
        assertEquals(MonitoringStatus.STOPPED, finalized.state.monitoringStatus)
        assertFalse(finalized.state.monitoringEngaged)
    }

    @Test
    fun stoppingIdleMonitoringReleasesCameraImmediately() {
        val coordinator = activeCoordinator()

        val stopped = coordinator.requestStopMonitoring(RecordingPhase.IDLE)

        assertEquals(MonitoringStatus.STOPPED, stopped.state.monitoringStatus)
        assertEquals(LifecycleCommand.NONE, stopped.command)
    }

    @Test
    fun cameraCallbacksMapToActualMonitoringStatuses() {
        val coordinator = DmsLifecycleCoordinator()

        assertEquals(MonitoringStatus.STARTING, coordinator.state.monitoringStatus)
        assertEquals(
            MonitoringStatus.ACTIVE,
            coordinator.onCameraStatus(CameraPreviewStatus.ACTIVE).state.monitoringStatus,
        )
        assertEquals(
            MonitoringStatus.ERROR,
            coordinator.onCameraStatus(CameraPreviewStatus.ERROR).state.monitoringStatus,
        )
        assertEquals(
            MonitoringStatus.STARTING,
            coordinator.startMonitoring().state.monitoringStatus,
        )
    }

    private fun activeCoordinator() = DmsLifecycleCoordinator().also {
        it.onCameraStatus(CameraPreviewStatus.ACTIVE)
    }
}
