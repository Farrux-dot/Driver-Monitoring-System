package com.example.dms.core.contracts

import com.example.dms.core.features.FacialFeatureLandmarks
import com.example.dms.core.features.HeadPoseGeometry
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedContractTest {
    private val json = Json { ignoreUnknownKeys = false }

    @Test
    fun canonicalObservationDecodesStrictly() {
        val event = json.decodeFromString<ObservationEventV1>(resource("fixtures/canonical_observation_v1.json"))

        assertEquals(DMS_CONTRACT_VERSION, event.schemaVersion)
        assertEquals(DMS_CONFIG_VERSION, event.configVersion)
        assertEquals(RecordType.OBSERVATION, event.recordType)
        assertEquals(DmsPlatform.DESKTOP, event.platform)
        assertEquals(RiskState.MONITORING_LIMITED, event.ruleEngineOutput.riskState)
        assertTrue(event.ruleEngineOutput.riskReasons.contains("insufficient_eye_data"))
    }

    @Test
    fun canonicalSessionStartDecodesStrictly() {
        val session = json.decodeFromString<SessionStartV1>(resource("fixtures/canonical_session_start_v1.json"))

        assertEquals(DMS_CONTRACT_VERSION, session.schemaVersion)
        assertEquals(DMS_CONFIG_VERSION, session.configVersion)
        assertEquals(SessionRecordType.SESSION_START, session.recordType)
        assertEquals(0L, session.elapsedMs)
        assertEquals("front", session.camera.lensFacing)
    }

    @Test
    fun goldenTimeSeriesFixturesAreSharedTestResources() {
        val fixtures = listOf(
            "fixtures/eye_closure_timeline_v1.json",
            "fixtures/attention_timeline_v1.json",
            "fixtures/yawn_timeline_v1.json",
            "fixtures/perclos_timeline_v1.json",
        ).map { json.decodeFromString<TimeSeriesFixtureV1>(resource(it)) }

        assertEquals(
            setOf("eye_closure", "attention", "yawn", "perclos"),
            fixtures.map { it.fixtureType }.toSet(),
        )
        fixtures.forEach { fixture ->
            assertEquals(DMS_CONTRACT_VERSION, fixture.contractVersion)
            assertTrue(fixture.samples.isNotEmpty())
            assertEquals(
                fixture.samples.map { it.timestampSeconds }.sorted(),
                fixture.samples.map { it.timestampSeconds },
            )
        }
    }

    @Test
    fun behaviorAndLandmarkContractsUseTheSameVersion() {
        val behavior = json.parseToJsonElement(resource("contracts/behavior-v1.json")).jsonObject
        val landmarks = json.parseToJsonElement(resource("contracts/landmarks-v1.json")).jsonObject

        assertEquals(DMS_CONTRACT_VERSION, behavior.getValue("contract_version").jsonPrimitive.content)
        assertEquals(DMS_CONFIG_VERSION, behavior.getValue("config_version").jsonPrimitive.content)
        assertEquals(DMS_CONTRACT_VERSION, landmarks.getValue("contract_version").jsonPrimitive.content)
        val model = landmarks.getValue("model_asset").jsonObject
        assertEquals("pinned_for_android", model.getValue("status").jsonPrimitive.content)
        assertEquals("float16/1", model.getValue("version").jsonPrimitive.content)
        assertEquals("1.1.0", model.getValue("tasks_vision_version").jsonPrimitive.content)

        val eyes = landmarks.getValue("eyes").jsonObject
        assertEquals(
            FacialFeatureLandmarks.LEFT_EYE,
            eyes.getValue("anatomical_left").jsonArray.map { it.jsonPrimitive.int },
        )
        assertEquals(
            FacialFeatureLandmarks.RIGHT_EYE,
            eyes.getValue("anatomical_right").jsonArray.map { it.jsonPrimitive.int },
        )
        val mouth = landmarks.getValue("mouth").jsonObject
        assertEquals(
            FacialFeatureLandmarks.UPPER_LIP_CENTER,
            mouth.getValue("upper_lip_center").jsonPrimitive.int,
        )
        assertEquals(
            FacialFeatureLandmarks.LOWER_LIP_CENTER,
            mouth.getValue("lower_lip_center").jsonPrimitive.int,
        )
        assertEquals(
            FacialFeatureLandmarks.LEFT_MOUTH_CORNER,
            mouth.getValue("left_corner").jsonPrimitive.int,
        )
        assertEquals(
            FacialFeatureLandmarks.RIGHT_MOUTH_CORNER,
            mouth.getValue("right_corner").jsonPrimitive.int,
        )

        val headPose = landmarks.getValue("head_pose").jsonObject
        assertEquals(
            HeadPoseGeometry.LANDMARK_INDICES,
            headPose.getValue("landmark_indices").jsonArray.map { it.jsonPrimitive.int },
        )
        val expectedModelPoints = headPose.getValue("face_model_points").jsonArray.map { point ->
            point.jsonArray.map { it.jsonPrimitive.double }
        }
        val actualModelPoints = HeadPoseGeometry.FACE_MODEL_POINTS.map { point ->
            listOf(point.x, point.y, point.z)
        }
        assertEquals(expectedModelPoints, actualModelPoints)
        val forward = headPose.getValue("forward_reference_deg").jsonObject
        assertEquals(0.0, forward.getValue("yaw").jsonPrimitive.double, 0.0)
        assertEquals(0.0, forward.getValue("pitch").jsonPrimitive.double, 0.0)
        assertEquals(0.0, forward.getValue("roll").jsonPrimitive.double, 0.0)
    }

    private fun resource(path: String): String = requireNotNull(
        javaClass.classLoader.getResource(path),
    ) { "Missing shared contract resource: $path" }.readText()
}
