package com.example.dms.core.monitoring

import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.TimeSeriesFixtureV1
import com.example.dms.core.features.HeadPose
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DistractionParityTest {
    private val json = Json { ignoreUnknownKeys = false }
    private val config = desktopParityConfig()

    @Test
    fun defaultConfigurationMatchesSharedDesktopContract() {
        assertEquals(config, DistractionConfig())
    }

    @Test
    fun attentionTimelineMatchesSharedDesktopFixture() {
        val fixture = json.decodeFromString<TimeSeriesFixtureV1>(
            resource("fixtures/attention_timeline_v1.json"),
        )
        val tracker = DistractionTracker(config)

        fixture.samples.forEach { sample ->
            val rawPose = sample.input.getValue("pose_deg")
            val pose = if (rawPose === JsonNull) {
                null
            } else {
                rawPose.jsonObject.let {
                    HeadPose(
                        yawDegrees = it.getValue("yaw").jsonPrimitive.double,
                        pitchDegrees = it.getValue("pitch").jsonPrimitive.double,
                        rollDegrees = it.getValue("roll").jsonPrimitive.double,
                    )
                }
            }
            val actual = tracker.update(
                faceDetected = sample.input.getValue("face_detected").jsonPrimitive.content.toBoolean(),
                pose = pose,
                timestampSeconds = sample.timestampSeconds,
            )
            val expected = sample.expected

            assertEquals(
                expected.getValue("attention_state").jsonPrimitive.content,
                actual.attentionState.name.lowercase(),
            )
            assertEquals(
                expected.getValue("looking_away_duration_s").jsonPrimitive.double,
                actual.lookingAwayDurationSeconds,
                TOLERANCE,
            )
            assertEquals(
                expected.getValue("face_absent_duration_s").jsonPrimitive.double,
                actual.faceAbsentDurationSeconds,
                TOLERANCE,
            )
        }
    }

    @Test
    fun cameraInactiveTimeDoesNotBecomeFaceAbsenceOrLookingAway() {
        val tracker = DistractionTracker(config)
        tracker.update(true, HeadPose(35.0, 0.0, 0.0), 0.0)
        val unavailable = tracker.markCameraUnavailable(1.0)
        val resumed = tracker.update(true, HeadPose(0.0, 0.0, 0.0), 10.0)

        assertEquals(AttentionState.POSE_UNAVAILABLE, unavailable.attentionState)
        assertEquals(AttentionState.FORWARD, resumed.attentionState)
        assertEquals(0.0, resumed.lookingAwayDurationSeconds, TOLERANCE)
        assertEquals(0.0, resumed.faceAbsentDurationSeconds, TOLERANCE)
    }

    @Test
    fun trackerRejectsTimeReversal() {
        val tracker = DistractionTracker(config)
        tracker.update(true, HeadPose(0.0, 0.0, 0.0), 2.0)
        assertThrows(IllegalArgumentException::class.java) {
            tracker.update(true, HeadPose(0.0, 0.0, 0.0), 1.0)
        }
    }

    private fun desktopParityConfig(): DistractionConfig {
        val attention = json.parseToJsonElement(
            resource("contracts/behavior-v1.json"),
        ).jsonObject.getValue("attention").jsonObject
        return DistractionConfig(
            briefGlanceGraceSeconds = attention.double("looking_away_persistence_s"),
            faceAbsenceThresholdSeconds = attention.double("face_absence_persistence_s"),
            maximumYawDegrees = attention.double("maximum_forward_yaw_deg"),
            maximumPitchDegrees = attention.double("maximum_forward_pitch_deg"),
            maximumRollDegrees = attention.double("maximum_forward_roll_deg"),
        )
    }

    private fun resource(path: String): String = requireNotNull(javaClass.classLoader.getResource(path)) {
        "Missing shared resource: $path"
    }.readText()

    private fun kotlinx.serialization.json.JsonObject.double(key: String): Double =
        getValue(key).jsonPrimitive.double

    private companion object {
        const val TOLERANCE = 1e-12
    }
}
