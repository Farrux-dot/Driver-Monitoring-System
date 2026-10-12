package com.example.dms.core.monitoring

import com.example.dms.core.alerts.AlertManager
import com.example.dms.core.alerts.VisualAlertLatch
import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.MouthState
import com.example.dms.core.features.HeadPose
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrowsinessRecoveryTest {
    private val json = Json { ignoreUnknownKeys = false }

    @Test
    fun recoveryTimelinePreservesPerclosButClearsPersistentWarning() {
        val assessor = DrowsinessAssessor()
        val riskEngine = RiskEngine()
        val alertManager = AlertManager()
        val latch = VisualAlertLatch()

        recoveryFixture().forEach { element ->
            val sample = element.jsonObject
            val input = sample.getValue("input").jsonObject
            val expected = sample.getValue("expected").jsonObject
            val timestamp = sample.getValue("timestamp_s").jsonPrimitive.double
            val perclos = input.getValue("perclos").jsonPrimitive.double
            val observation = assessor.evaluate(
                temporal(
                    eyeState = EyeState.valueOf(
                        input.getValue("eye_state").jsonPrimitive.content.uppercase(),
                    ),
                    closureSeconds = input.getValue("closure_s").jsonPrimitive.double,
                    prolonged = input.getValue("prolonged").jsonPrimitive.boolean,
                    perclos = perclos,
                ),
                timestamp,
            )
            val risk = riskEngine.evaluate(observation, FORWARD, NO_YAWN)
            val alert = alertManager.update(risk, timestamp)
            val display = latch.update(alert, timestamp)

            assertEquals(expected.string("drowsiness_state"), observation.state.name.lowercase())
            assertEquals(expected.string("recovery_phase"), observation.recoveryPhase.name.lowercase())
            assertEquals(perclos, observation.perclos!!, TOLERANCE)
            assertEquals(expected.string("risk_state"), risk.riskState.name.lowercase())
            assertEquals(
                expected.getValue("reasons").jsonArray.map { it.jsonPrimitive.content },
                risk.reasons,
            )
            assertEquals(expected.getValue("active_warning").jsonPrimitive.boolean, risk.activeWarningRequired)
            assertEquals(expected.getValue("alert_level").jsonPrimitive.int, alert.level.value)
            assertEquals(expected.getValue("cancel_output").jsonPrimitive.boolean, alert.cancelActiveOutput)
            assertEquals(expected.getValue("display_level").jsonPrimitive.int, display.level.value)
            assertEquals(expected.getValue("display_held").jsonPrimitive.boolean, display.isHeld)
        }
    }

    @Test
    fun confirmedOpenRecoveryTimeIsStableAcrossFrameRates() {
        listOf(10, 30).forEach { fps ->
            val assessor = DrowsinessAssessor()
            assessor.evaluate(temporal(EyeState.CLOSED, 2.0, true, 0.8), 0.0)

            val firstOpen = 1.0 / fps
            var clearedAt: Double? = null
            repeat(2 * fps) { index ->
                val timestamp = (index + 1).toDouble() / fps
                val result = assessor.evaluate(
                    temporal(EyeState.OPEN, 0.0, false, 0.8),
                    timestamp,
                )
                if (result.state != DrowsinessState.HIGH && clearedAt == null) {
                    clearedAt = timestamp
                }
            }

            val elapsed = requireNotNull(clearedAt) - firstOpen
            assertTrue("fps=$fps elapsed=$elapsed", elapsed >= 1.0 - TOLERANCE)
            assertTrue("fps=$fps elapsed=$elapsed", elapsed < 1.0 + 1.0 / fps + TOLERANCE)
        }
    }

    @Test
    fun missingEyeObservationRestartsOpenConfirmation() {
        val assessor = DrowsinessAssessor()
        assessor.evaluate(temporal(EyeState.CLOSED, 2.0, true, 0.8), 0.0)
        assessor.evaluate(temporal(EyeState.OPEN, 0.0, false, 0.8), 0.1)
        assessor.evaluate(temporal(EyeState.OPEN, 0.0, false, 0.8), 0.6)

        val missing = assessor.evaluate(temporal(EyeState.UNKNOWN, 0.0, false, 0.8), 0.7)
        val reopened = assessor.evaluate(temporal(EyeState.OPEN, 0.0, false, 0.8), 0.8)
        val notYetRecovered = assessor.evaluate(temporal(EyeState.OPEN, 0.0, false, 0.8), 1.79)
        val recovered = assessor.evaluate(temporal(EyeState.OPEN, 0.0, false, 0.8), 1.8)

        assertEquals(DrowsinessState.HIGH, missing.state)
        assertEquals(DrowsinessRecoveryPhase.CONFIRMING_OPEN, reopened.recoveryPhase)
        assertEquals(DrowsinessState.HIGH, notYetRecovered.state)
        assertEquals(DrowsinessState.ELEVATED, recovered.state)
        assertEquals(DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY, recovered.recoveryPhase)
    }

    private fun temporal(
        eyeState: EyeState,
        closureSeconds: Double,
        prolonged: Boolean,
        perclos: Double,
    ) = DriverTemporalObservation(
        eye = EyeClosureStatus(eyeState, closureSeconds, 0, null, prolonged),
        perclos = PerclosObservation(perclos, 30.0, perclos * 30.0, 0.5, 15.0),
        yawn = NO_YAWN,
    )

    private fun recoveryFixture() = json.parseToJsonElement(
        requireNotNull(javaClass.classLoader.getResource("fixtures/drowsiness_recovery_timeline_v1.json")) {
            "Missing shared drowsiness recovery fixture."
        }.readText(),
    ).jsonObject.getValue("samples").jsonArray

    private fun kotlinx.serialization.json.JsonObject.string(key: String): String =
        getValue(key).jsonPrimitive.content

    private companion object {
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
