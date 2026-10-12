package com.example.dms.core.monitoring

import com.example.dms.core.alerts.AlertLevel
import com.example.dms.core.alerts.AlertManager
import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.MouthState
import com.example.dms.core.contracts.RiskState
import com.example.dms.core.features.HeadPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatedBlinkDiagnosticTest {
    @Test
    fun separateShortBlinksResetClosureAtFiveTenAndThirtyFps() {
        listOf(5, 10, 30).forEach { fps ->
            val monitor = DriverTemporalMonitor()
            var observation: DriverTemporalObservation? = null
            val cycleFrames = 2 * fps
            val blinkStartFrame = fps
            val closedFrames = maxOf(1, fps / 5)
            repeat(20 * fps + 1) { frame ->
                val timestamp = frame.toDouble() / fps
                val cycleFrame = frame % cycleFrames
                val isClosed = cycleFrame in blinkStartFrame until (blinkStartFrame + closedFrames)
                val ear = if (isClosed) CLOSED_EAR else OPEN_EAR
                observation = monitor.update(ear, CLOSED_MOR, timestamp)
            }

            val result = requireNotNull(observation)
            assertEquals("fps=$fps", EyeState.OPEN, result.eye.eyeState)
            assertEquals("fps=$fps", 0.0, result.eye.eyeClosureDurationSeconds, TOLERANCE)
            assertFalse("fps=$fps", result.eye.prolongedEyeClosure)
            assertTrue("fps=$fps", result.eye.blinkCount >= 9)
            assertTrue("fps=$fps", requireNotNull(result.perclos.perclos) < 0.15)
        }
    }

    @Test
    fun sustainedClosureRemainsDistinctFromRepeatedBlinks() {
        val tracker = EyeClosureTracker()
        tracker.update(OPEN_EAR, 0.0)
        tracker.update(CLOSED_EAR, 0.1)
        val prolonged = tracker.update(CLOSED_EAR, 1.0)

        assertEquals(EyeState.CLOSED, prolonged.eyeState)
        assertTrue(prolonged.prolongedEyeClosure)
        assertEquals(0, prolonged.blinkCount)
    }

    @Test
    fun perclosOnlyEvidenceCannotBecomeAcuteHighRisk() {
        val assessor = DrowsinessAssessor()
        val temporal = DriverTemporalObservation(
            eye = EyeClosureStatus(EyeState.OPEN, 0.0, 18, 0.20, false),
            perclos = PerclosObservation(0.80, 20.0, 16.0, 1.0 / 3.0, 15.0),
            yawn = NO_YAWN,
        )

        val drowsiness = assessor.evaluate(temporal, 20.0)
        val risk = RiskEngine().evaluate(drowsiness, FORWARD, NO_YAWN)
        val alert = AlertManager().update(risk, 20.0)

        assertEquals(70.0, drowsiness.score!!, TOLERANCE)
        assertEquals(DrowsinessState.ELEVATED, drowsiness.state)
        assertEquals(DrowsinessRecoveryPhase.PERCLOS_ONLY, drowsiness.recoveryPhase)
        assertEquals(RiskState.NORMAL, risk.riskState)
        assertFalse(risk.activeWarningRequired)
        assertEquals(AlertLevel.NONE, alert.level)
    }

    @Test
    fun frequentSeparateBlinksKeepHighPerclosWithoutAcuteRisk() {
        val monitor = DriverTemporalMonitor()
        monitor.update(OPEN_EAR, CLOSED_MOR, 0.0)
        var temporal: DriverTemporalObservation? = null
        repeat(25) { cycle ->
            val start = cycle * 0.7
            listOf(0.1, 0.2, 0.3, 0.4).forEach { offset ->
                temporal = monitor.update(CLOSED_EAR, CLOSED_MOR, start + offset)
            }
            listOf(0.5, 0.6, 0.7).forEach { offset ->
                temporal = monitor.update(OPEN_EAR, CLOSED_MOR, start + offset)
            }
        }

        val finalTemporal = requireNotNull(temporal)
        val drowsiness = DrowsinessAssessor().evaluate(finalTemporal, 17.5)
        val risk = RiskEngine().evaluate(drowsiness, FORWARD, NO_YAWN)
        val alert = AlertManager().update(risk, 17.5)

        assertEquals(25, finalTemporal.eye.blinkCount)
        assertEquals(EyeState.OPEN, finalTemporal.eye.eyeState)
        assertEquals(0.0, finalTemporal.eye.eyeClosureDurationSeconds, TOLERANCE)
        assertTrue(requireNotNull(finalTemporal.perclos.perclos) > 0.40)
        assertEquals(DrowsinessRecoveryPhase.PERCLOS_ONLY, drowsiness.recoveryPhase)
        assertEquals(RiskState.NORMAL, risk.riskState)
        assertEquals(AlertLevel.NONE, alert.level)
    }

    @Test
    fun perclosRemainsAvailableAsSupportingEvidence() {
        val drowsiness = DrowsinessObservation(
            state = DrowsinessState.ELEVATED,
            score = 70.0,
            perclos = 0.80,
            observedSeconds = 20.0,
            coverage = 1.0 / 3.0,
            currentClosureSeconds = 0.0,
            recoveryPhase = DrowsinessRecoveryPhase.PERCLOS_ONLY,
        )
        val yawn = NO_YAWN.copy(sustainedYawnObserved = true)

        val risk = RiskEngine().evaluate(drowsiness, FORWARD, yawn)

        assertEquals(RiskState.DROWSY, risk.riskState)
        assertTrue(risk.activeWarningRequired)
        assertEquals(
            listOf("historical_perclos_evidence", "sustained_mouth_opening"),
            risk.reasons,
        )
    }

    private companion object {
        const val OPEN_EAR = 0.30
        const val CLOSED_EAR = 0.15
        const val CLOSED_MOR = 0.10
        const val TOLERANCE = 1e-9
        val FORWARD = DistractionObservation(
            AttentionState.FORWARD,
            0.0,
            0.0,
            HeadPose(0.0, 0.0, 0.0),
        )
        val NO_YAWN = YawnStatus(MouthState.CLOSED, 0.0, 0, null, false)
    }
}
