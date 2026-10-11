package com.example.dms.core.monitoring

import com.example.dms.core.alerts.AlertLevel
import com.example.dms.core.alerts.AlertManager
import com.example.dms.core.alerts.VisualAlertLatch
import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.MouthState
import com.example.dms.core.features.HeadPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EyeStateDiagnosticTest {
    @Test
    fun reopeningEndsClosureAtTenAndThirtyFps() {
        listOf(10, 30).forEach { fps ->
            val tracker = EyeClosureTracker()
            tracker.update(OPEN_EAR, 0.0)
            repeat((0.6 * fps).toInt()) { index ->
                tracker.update(CLOSED_EAR, (index + 1).toDouble() / fps)
            }

            val reopened = tracker.update(OPEN_EAR, 0.7)

            assertEquals("fps=$fps", EyeState.OPEN, reopened.eyeState)
            assertEquals("fps=$fps", 0.0, reopened.eyeClosureDurationSeconds, TOLERANCE)
            assertEquals("fps=$fps", 1, reopened.blinkCount)
            assertFalse("fps=$fps", reopened.prolongedEyeClosure)
        }
    }

    @Test
    fun reopeningEndsProlongedClosureWithoutCountingItAsBlink() {
        listOf(10, 30).forEach { fps ->
            val tracker = EyeClosureTracker()
            tracker.update(OPEN_EAR, 0.0)
            var closed = tracker.update(CLOSED_EAR, 1.0 / fps)
            repeat(fps) { index ->
                closed = tracker.update(CLOSED_EAR, (index + 2).toDouble() / fps)
            }
            assertTrue("fps=$fps", closed.prolongedEyeClosure)

            val reopened = tracker.update(OPEN_EAR, 1.2)

            assertEquals(EyeState.OPEN, reopened.eyeState)
            assertEquals(0.0, reopened.eyeClosureDurationSeconds, TOLERANCE)
            assertEquals(0, reopened.blinkCount)
        }
    }

    @Test
    fun missingLandmarksInterruptClosureAndPerclosExcludesThem() {
        val tracker = EyeClosureTracker()
        tracker.update(OPEN_EAR, 0.0)
        tracker.update(CLOSED_EAR, 0.1)
        tracker.update(CLOSED_EAR, 0.3)
        val missing = tracker.update(null, 0.4)
        val reopened = tracker.update(OPEN_EAR, 0.5)

        assertEquals(EyeState.UNKNOWN, missing.eyeState)
        assertEquals(0.0, missing.eyeClosureDurationSeconds, TOLERANCE)
        assertEquals(EyeState.OPEN, reopened.eyeState)
        assertEquals(0, reopened.blinkCount)

        listOf(10, 30).forEach { fps ->
            val config = TemporalMonitoringConfig(
                perclosWindowSeconds = 10.0,
                minimumPerclosObservedSeconds = 5.0,
            )
            val perclos = PerclosMonitor(config)
            var result: PerclosObservation? = null
            repeat(10 * fps + 1) { frame ->
                val timestamp = frame.toDouble() / fps
                val state = when {
                    timestamp < 2.0 -> EyeState.OPEN
                    timestamp < 4.0 -> EyeState.CLOSED
                    timestamp < 6.0 -> EyeState.UNKNOWN
                    else -> EyeState.OPEN
                }
                result = perclos.update(state, timestamp)
            }
            val finalResult = requireNotNull(result)
            assertEquals("fps=$fps", 8.0, finalResult.observedSeconds, 1e-9)
            assertEquals("fps=$fps", 2.0, finalResult.closedSeconds, 1e-9)
            assertEquals("fps=$fps", 0.25, requireNotNull(finalResult.perclos), 1e-9)
        }
    }

    @Test
    fun genuineEvidenceRecoveryDeescalatesRiskAndAlert() {
        val riskEngine = RiskEngine()
        val alertManager = AlertManager()
        val latch = VisualAlertLatch()
        val distraction = DistractionObservation(
            AttentionState.FORWARD,
            0.0,
            0.0,
            HeadPose(0.0, 0.0, 0.0),
        )
        val yawn = YawnStatus(MouthState.CLOSED, 0.0, 0, null, false)
        val high = riskEngine.evaluate(drowsiness(DrowsinessState.HIGH, 100.0), distraction, yawn)
        val highDecision = alertManager.update(high, 0.0)
        latch.update(highDecision, 0.0)
        assertEquals(AlertLevel.PERSISTENT, highDecision.level)

        val normal = riskEngine.evaluate(drowsiness(DrowsinessState.NORMAL, 0.0), distraction, yawn)
        val clearDecision = alertManager.update(normal, 1.0)
        val held = latch.update(clearDecision, 1.0)
        val cleared = latch.update(alertManager.update(normal, 3.0), 3.0)

        assertEquals(AlertLevel.NONE, clearDecision.level)
        assertTrue(held.visible && held.isHeld)
        assertFalse(cleared.visible)
    }

    private fun drowsiness(state: DrowsinessState, score: Double) = DrowsinessObservation(
        state,
        score,
        if (state == DrowsinessState.HIGH) 1.0 else 0.0,
        20.0,
        1.0 / 3.0,
        0.0,
    )

    private companion object {
        const val OPEN_EAR = 0.30
        const val CLOSED_EAR = 0.15
        const val TOLERANCE = 1e-12
    }
}
