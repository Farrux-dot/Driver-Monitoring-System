package com.example.dms.core.features

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadPoseParityTest {
    private val json = Json { ignoreUnknownKeys = false }

    @Test
    fun sharedKnownRotationsUseDesktopEulerConvention() {
        val fixture = json.parseToJsonElement(
            resource("fixtures/head_pose_projection_v1.json"),
        ).jsonObject

        fixture.getValue("cases").jsonArray.forEach { element ->
            val case = element.jsonObject
            val matrix = case.getValue("rotation_matrix").jsonArray.map { row ->
                row.jsonArray.map { it.jsonPrimitive.double }
            }
            val expected = case.getValue("expected").jsonObject
            val actual = rotationMatrixToEulerAngles(matrix)

            assertEquals(expected.double("yaw"), actual.yawDegrees, TOLERANCE)
            assertEquals(expected.double("pitch"), actual.pitchDegrees, TOLERANCE)
            assertEquals(expected.double("roll"), actual.rollDegrees, TOLERANCE)
        }
    }

    @Test
    fun identityIsForwardAndNotAPitchFlip() {
        val forward = rotationMatrixToEulerAngles(
            listOf(
                listOf(1.0, 0.0, 0.0),
                listOf(0.0, 1.0, 0.0),
                listOf(0.0, 0.0, 1.0),
            ),
        )

        assertEquals(HeadPose(0.0, 0.0, 0.0), forward)
        assertTrue(isApproximatelyForward(forward))
        assertFalse(isApproximatelyForward(HeadPose(0.0, 174.0, 0.0)))
    }

    @Test
    fun canonicalizationMatchesDesktopHalfOpenRange() {
        assertEquals(
            HeadPose(1.0, -1.0, -180.0),
            canonicalizeHeadPose(HeadPose(361.0, -361.0, 540.0)),
        )
    }

    private fun resource(path: String): String = requireNotNull(javaClass.classLoader.getResource(path)) {
        "Missing shared resource: $path"
    }.readText()

    private fun kotlinx.serialization.json.JsonObject.double(key: String): Double =
        getValue(key).jsonPrimitive.double

    private companion object {
        const val TOLERANCE = 1e-9
    }
}
