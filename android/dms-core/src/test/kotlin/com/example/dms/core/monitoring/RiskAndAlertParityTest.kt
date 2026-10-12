package com.example.dms.core.monitoring

import com.example.dms.core.alerts.AlertManager
import com.example.dms.core.alerts.AlertConfig
import com.example.dms.core.alerts.VisualAlertLatch
import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.MouthState
import com.example.dms.core.contracts.RiskState
import com.example.dms.core.features.HeadPose
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class RiskAndAlertParityTest {
    private val json = Json { ignoreUnknownKeys = false }

    @Test
    fun drowsinessScoringMatchesSharedDesktopFixture() {
        val cases = fixture("fixtures/drowsiness_scoring_v1.json")
            .jsonObject.getValue("cases").jsonArray
        cases.forEach { element ->
            val case = element.jsonObject
            val input = case.getValue("input").jsonObject
            val expected = case.getValue("expected").jsonObject
            val perclosElement = input.getValue("perclos")
            val perclos = if (perclosElement === JsonNull) null else perclosElement.jsonPrimitive.double
            val observation = DriverTemporalObservation(
                eye = EyeClosureStatus(
                    eyeState = if (input.getValue("closure_s").jsonPrimitive.double > 0.0) {
                        EyeState.CLOSED
                    } else {
                        EyeState.OPEN
                    },
                    eyeClosureDurationSeconds = input.getValue("closure_s").jsonPrimitive.double,
                    blinkCount = 0,
                    lastBlinkDurationSeconds = null,
                    prolongedEyeClosure =
                        input.getValue("closure_s").jsonPrimitive.double >= 0.8,
                ),
                perclos = PerclosObservation(
                    perclos = perclos,
                    observedSeconds = input.getValue("observed_s").jsonPrimitive.double,
                    closedSeconds = if (perclos == null) 0.0 else {
                        perclos * input.getValue("observed_s").jsonPrimitive.double
                    },
                    coverage = input.getValue("coverage").jsonPrimitive.double,
                    minimumRequiredObservedSeconds = 15.0,
                ),
                yawn = yawn(false),
            )

            val actual = DrowsinessAssessor().evaluate(observation, 0.0)

            assertEquals(
                expected.getValue("state").jsonPrimitive.content,
                actual.state.name.lowercase(),
            )
            val expectedScore = expected.getValue("score")
            if (expectedScore === JsonNull) {
                assertEquals(null, actual.score)
            } else {
                assertEquals(expectedScore.jsonPrimitive.double, actual.score!!, TOLERANCE)
            }
        }
    }

    @Test
    fun riskPrecedenceAndReasonsMatchSharedDesktopFixture() {
        val cases = fixture("fixtures/risk_cases_v1.json")
            .jsonObject.getValue("cases").jsonArray
        val engine = RiskEngine()

        cases.forEach { element ->
            val case = element.jsonObject
            val input = case.getValue("input").jsonObject
            val expected = case.getValue("expected").jsonObject
            val drowsiness = DrowsinessObservation(
                state = DrowsinessState.valueOf(
                    input.getValue("drowsiness_state").jsonPrimitive.content.uppercase(),
                ),
                score = null,
                perclos = null,
                observedSeconds = 20.0,
                coverage = 0.5,
                currentClosureSeconds = 0.0,
            )
            val attention = AttentionState.valueOf(
                input.getValue("attention_state").jsonPrimitive.content.uppercase(),
            )
            val distraction = DistractionObservation(
                attentionState = attention,
                lookingAwayDurationSeconds =
                    input.getValue("looking_away_duration_s").jsonPrimitive.double,
                faceAbsentDurationSeconds = 0.0,
                pose = if (attention == AttentionState.FORWARD) HeadPose(0.0, 0.0, 0.0) else null,
            )
            val actual = engine.evaluate(
                drowsiness = drowsiness,
                distraction = distraction,
                yawn = yawn(input.getValue("sustained_yawn_observed").jsonPrimitive.boolean),
            )

            assertEquals(
                expected.getValue("risk_state").jsonPrimitive.content,
                actual.riskState.name.lowercase(),
            )
            assertEquals(
                expected.getValue("reasons").jsonArray.map { it.jsonPrimitive.content },
                actual.reasons,
            )
        }
    }

    @Test
    fun alertEscalationCooldownAndRetentionMatchSharedDesktopFixture() {
        val samples = fixture("fixtures/alert_timeline_v1.json")
            .jsonObject.getValue("samples").jsonArray
        val manager = AlertManager()
        val latch = VisualAlertLatch()

        samples.forEach { element ->
            val sample = element.jsonObject
            val input = sample.getValue("input").jsonObject
            val expected = sample.getValue("expected").jsonObject
            val timestamp = sample.getValue("timestamp_s").jsonPrimitive.double
            val assessment = RiskAssessment(
                riskState = RiskState.valueOf(
                    input.getValue("risk_state").jsonPrimitive.content.uppercase(),
                ),
                reasons = input.getValue("reasons").jsonArray.map { it.jsonPrimitive.content },
            )
            val decision = manager.update(assessment, timestamp)
            val display = latch.update(decision, timestamp)

            assertEquals(expected.getValue("alert_level").jsonPrimitive.int, decision.level.value)
            assertEquals(expected.getValue("message").jsonPrimitive.content, decision.message)
            assertEquals(expected.getValue("show_visual").jsonPrimitive.boolean, decision.showVisual)
            assertEquals(expected.getValue("emit_audio").jsonPrimitive.boolean, decision.emitAudio)
            assertEquals(
                expected["cancel_output"]?.jsonPrimitive?.boolean ?: false,
                decision.cancelActiveOutput,
            )
            assertEquals(expected.getValue("display_level").jsonPrimitive.int, display.level.value)
            assertEquals(expected.getValue("display_message").jsonPrimitive.content, display.message)
            assertEquals(expected.getValue("display_visible").jsonPrimitive.boolean, display.visible)
            assertEquals(expected.getValue("display_is_held").jsonPrimitive.boolean, display.isHeld)
        }
    }

    @Test
    fun defaultConfigurationsMatchSharedDesktopContract() {
        val behavior = fixture("contracts/behavior-v1.json").jsonObject
        val drowsiness = behavior.getValue("drowsiness").jsonObject
        val risk = behavior.getValue("risk").jsonObject
        val alerts = behavior.getValue("alerts").jsonObject

        assertEquals(
            DrowsinessAssessmentConfig(
                elevatedPerclosThreshold = drowsiness.double("elevated_perclos_threshold"),
                highPerclosThreshold = drowsiness.double("high_perclos_threshold"),
                prolongedClosureReferenceSeconds =
                    drowsiness.double("prolonged_closure_reference_s"),
                perclosScoreWeight = drowsiness.double("perclos_score_weight"),
                closureScoreWeight = drowsiness.double("closure_score_weight"),
                elevatedScoreThreshold = drowsiness.double("elevated_score_threshold"),
                highScoreThreshold = drowsiness.double("high_score_threshold"),
                confirmedOpenRecoverySeconds =
                    drowsiness.double("confirmed_open_recovery_s"),
            ),
            DrowsinessAssessmentConfig(),
        )
        assertEquals(
            RiskConfig(
                continuousLookingAwayHighRiskSeconds =
                    risk.double("continuous_looking_away_high_risk_s"),
                historicalPerclosRiskHoldSeconds =
                    risk.double("historical_perclos_risk_hold_s"),
            ),
            RiskConfig(),
        )
        assertEquals(
            AlertConfig(
                audioEscalationDelaySeconds = alerts.double("audio_escalation_delay_s"),
                level2AudioCooldownSeconds = alerts.double("level_2_audio_cooldown_s"),
                level3AudioCooldownSeconds = alerts.double("level_3_audio_cooldown_s"),
            ),
            AlertConfig(),
        )
    }

    @Test
    fun expiredHistoricalPerclosDoesNotHideCurrentDistraction() {
        val historical = DrowsinessObservation(
            state = DrowsinessState.ELEVATED,
            score = 54.0,
            perclos = 0.54,
            observedSeconds = 20.0,
            coverage = 0.5,
            currentClosureSeconds = 0.0,
            recoveryPhase = DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY,
            historicalRecoverySeconds = 2.0,
        )
        val distraction = DistractionObservation(
            attentionState = AttentionState.LOOKING_AWAY,
            lookingAwayDurationSeconds = 3.0,
            faceAbsentDurationSeconds = 0.0,
            pose = null,
        )

        val assessment = RiskEngine().evaluate(historical, distraction, yawn(false))

        assertEquals(RiskState.DISTRACTED, assessment.riskState)
        assertEquals(listOf("looking_away"), assessment.reasons)
    }

    private fun yawn(sustained: Boolean) = YawnStatus(
        mouthState = if (sustained) MouthState.OPEN else MouthState.CLOSED,
        mouthOpenDurationSeconds = if (sustained) 2.0 else 0.0,
        yawnCount = 0,
        lastYawnDurationSeconds = null,
        sustainedYawnObserved = sustained,
    )

    private fun fixture(path: String) = json.parseToJsonElement(
        requireNotNull(javaClass.classLoader.getResource(path)) {
            "Missing shared resource: $path"
        }.readText(),
    )

    private fun kotlinx.serialization.json.JsonObject.double(key: String): Double =
        getValue(key).jsonPrimitive.double

    private companion object {
        const val TOLERANCE = 1e-9
    }
}
