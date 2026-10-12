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
        assertTrue(finalized.clearCameraState)
    }

    @Test
    fun backgroundStopsCameraFinalizesRecordingAndResumesAfterCompletion() {
        val coordinator = activeCoordinator()

        val background = coordinator.onHostStopped(
            RecordingPhase.RECORDING,
            changingConfigurations = false,
        )
        assertEquals(MonitoringStatus.STOPPED, background.state.monitoringStatus)
        assertEquals(LifecycleCommand.STOP_RECORDING, background.command)
        assertTrue(background.clearCameraState)

        val foregroundWhileSaving = coordinator.onHostStarted(
            permissionGranted = true,
            recordingPhase = RecordingPhase.STOPPING,
        )
        assertEquals(MonitoringStatus.STOPPED, foregroundWhileSaving.state.monitoringStatus)

        val resumed = coordinator.onRecordingPhaseChanged(RecordingPhase.IDLE)
        assertEquals(MonitoringStatus.STARTING, resumed.state.monitoringStatus)
        assertTrue(resumed.restartCameraController)
    }

    @Test
    fun configurationChangeRecreatesCameraWithoutStoppingRecording() {
        val coordinator = activeCoordinator()

        val rotation = coordinator.onHostStopped(
            RecordingPhase.RECORDING,
            changingConfigurations = true,
        )
        assertEquals(MonitoringStatus.STOPPED, rotation.state.monitoringStatus)
        assertEquals(LifecycleCommand.NONE, rotation.command)

        val recreated = coordinator.onHostStarted(
            permissionGranted = true,
            recordingPhase = RecordingPhase.RECORDING,
        )
        assertEquals(MonitoringStatus.STARTING, recreated.state.monitoringStatus)
        assertTrue(recreated.restartCameraController)
    }

    @Test
    fun permissionRevocationStopsRecordingAndRequiresPermissionBeforeRestart() {
        val coordinator = activeCoordinator()

        val revoked = coordinator.onCameraPermissionChanged(
            granted = false,
            recordingPhase = RecordingPhase.RECORDING,
        )
        assertEquals(MonitoringStatus.ERROR, revoked.state.monitoringStatus)
        assertEquals(LifecycleCommand.STOP_RECORDING, revoked.command)
        assertTrue(revoked.clearCameraState)

        val finalized = coordinator.onRecordingPhaseChanged(RecordingPhase.IDLE)
        assertEquals(MonitoringStatus.ERROR, finalized.state.monitoringStatus)

        val granted = coordinator.onCameraPermissionChanged(
            granted = true,
            recordingPhase = RecordingPhase.IDLE,
        )
        assertEquals(MonitoringStatus.STARTING, granted.state.monitoringStatus)
        assertTrue(granted.restartCameraController)
    }

    @Test
    fun deniedPermissionAtLaunchIsAnErrorWithoutCameraStart() {
        val coordinator = DmsLifecycleCoordinator()

        val denied = coordinator.onHostStarted(
            permissionGranted = false,
            recordingPhase = RecordingPhase.IDLE,
        )

        assertEquals(MonitoringStatus.ERROR, denied.state.monitoringStatus)
        assertFalse(denied.restartCameraController)
        assertTrue(denied.clearCameraState)
    }

    @Test
    fun cameraInterruptionFinalizesRecordingAndDoesNotLoopRestart() {
        val coordinator = activeCoordinator()

        val interrupted = coordinator.onCameraStatus(
            CameraPreviewStatus.ERROR,
            RecordingPhase.RECORDING,
        )
        assertEquals(MonitoringStatus.ERROR, interrupted.state.monitoringStatus)
        assertEquals(LifecycleCommand.STOP_RECORDING, interrupted.command)

        val finalized = coordinator.onRecordingPhaseChanged(RecordingPhase.IDLE)
        assertEquals(MonitoringStatus.ERROR, finalized.state.monitoringStatus)
        assertFalse(finalized.restartCameraController)

        val retry = coordinator.startMonitoring()
        assertEquals(MonitoringStatus.STARTING, retry.state.monitoringStatus)
        assertTrue(retry.restartCameraController)
    }

    @Test
    fun repeatedStartDoesNotCreateDuplicateController() {
        val coordinator = activeCoordinator()

        val duplicateStart = coordinator.startMonitoring()

        assertEquals(MonitoringStatus.ACTIVE, duplicateStart.state.monitoringStatus)
        assertFalse(duplicateStart.restartCameraController)
    }

    @Test
    fun stoppingIdleMonitoringReleasesCameraImmediately() {
        val coordinator = activeCoordinator()

        val stopped = coordinator.requestStopMonitoring(RecordingPhase.IDLE)

        assertEquals(MonitoringStatus.STOPPED, stopped.state.monitoringStatus)
        assertEquals(LifecycleCommand.NONE, stopped.command)
        assertTrue(stopped.clearCameraState)
    }

    @Test
    fun cameraCallbacksMapToActualMonitoringStatuses() {
        val coordinator = DmsLifecycleCoordinator()
        val launch = coordinator.onHostStarted(
            permissionGranted = true,
            recordingPhase = RecordingPhase.IDLE,
        )
        assertEquals(MonitoringStatus.STARTING, launch.state.monitoringStatus)
        assertEquals(
            MonitoringStatus.ACTIVE,
            coordinator.onCameraStatus(
                CameraPreviewStatus.ACTIVE,
                RecordingPhase.IDLE,
            ).state.monitoringStatus,
        )
        assertEquals(
            MonitoringStatus.ERROR,
            coordinator.onCameraStatus(
                CameraPreviewStatus.ERROR,
                RecordingPhase.IDLE,
            ).state.monitoringStatus,
        )
    }

    private fun activeCoordinator() = DmsLifecycleCoordinator().also {
        it.onHostStarted(
            permissionGranted = true,
            recordingPhase = RecordingPhase.IDLE,
        )
        it.onCameraStatus(CameraPreviewStatus.ACTIVE, RecordingPhase.IDLE)
    }
}
