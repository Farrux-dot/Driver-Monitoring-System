package com.example.dms.core.features

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FacialFeatureMetricsTest {
    private val json = Json { ignoreUnknownKeys = false }

    @Test
    fun sharedGeometryFixtureMatchesDesktopExpectedValues() {
        val fixture = json.decodeFromString<FeatureGeometryFixture>(
            resource("fixtures/facial_feature_geometry_v1.json"),
        )

        assertEquals("1.0.0", fixture.contractVersion)
        fixture.cases.forEach { testCase ->
            val landmarks = MutableList(fixture.minimumLandmarkCount) {
                NormalizedLandmark(0.0, 0.0, 0.0)
            }
            testCase.landmarks.forEach { point ->
                landmarks[point.index] = NormalizedLandmark(point.x, point.y, point.z)
            }

            val metrics = measureFacialFeatures(
                landmarks,
                testCase.imageWidth,
                testCase.imageHeight,
            )

            assertEquals(testCase.expected.leftEar, metrics.eyes.leftEar, TOLERANCE)
            assertEquals(testCase.expected.rightEar, metrics.eyes.rightEar, TOLERANCE)
            assertEquals(testCase.expected.averageEar, metrics.eyes.averageEar, TOLERANCE)
            assertEquals(testCase.expected.mor, metrics.mouth.openingRatio, TOLERANCE)
        }
    }

    @Test
    fun earRejectsOverlappingCorners() {
        val landmarks = List(6) { NormalizedLandmark(0.0, 0.0, 0.0) }

        assertThrows(IllegalArgumentException::class.java) {
            calculateEyeAspectRatio(landmarks, listOf(0, 1, 2, 3, 4, 5), 640, 480)
        }
    }

    @Test
    fun morRejectsMissingRequiredLandmarks() {
        assertThrows(IllegalArgumentException::class.java) {
            calculateMouthOpeningRatio(emptyList(), 640, 480)
        }
    }

    @Test
    fun frontCameraMirroringDoesNotChangeDistanceRatios() {
        val fixture = json.decodeFromString<FeatureGeometryFixture>(
            resource("fixtures/facial_feature_geometry_v1.json"),
        )
        val testCase = fixture.cases.first { it.caseId.contains("portrait") }
        val original = MutableList(fixture.minimumLandmarkCount) {
            NormalizedLandmark(0.0, 0.0, 0.0)
        }
        testCase.landmarks.forEach { point ->
            original[point.index] = NormalizedLandmark(point.x, point.y, point.z)
        }
        val mirrored = original.map { point -> point.copy(x = 1.0 - point.x) }

        val expected = measureFacialFeatures(original, testCase.imageWidth, testCase.imageHeight)
        val actual = measureFacialFeatures(mirrored, testCase.imageWidth, testCase.imageHeight)

        assertEquals(expected.eyes.leftEar, actual.eyes.leftEar, TOLERANCE)
        assertEquals(expected.eyes.rightEar, actual.eyes.rightEar, TOLERANCE)
        assertEquals(expected.mouth.openingRatio, actual.mouth.openingRatio, TOLERANCE)
    }

    @Test
    fun bilateralClosureEvidenceRequiresBothEyesBelowThreshold() {
        val asymmetricNoise = EyeAspectRatioMetrics(leftEar = 0.15, rightEar = 0.26)
        val bothClosed = EyeAspectRatioMetrics(leftEar = 0.15, rightEar = 0.17)

        assertEquals(0.26, asymmetricNoise.bilateralClosureEar, TOLERANCE)
        assertEquals(0.17, bothClosed.bilateralClosureEar, TOLERANCE)
    }

    private fun resource(path: String): String = requireNotNull(
        javaClass.classLoader.getResource(path),
    ) { "Missing shared fixture: $path" }.readText()

    private companion object {
        const val TOLERANCE = 1e-12
    }
}

@Serializable
private data class FeatureGeometryFixture(
    @SerialName("contract_version") val contractVersion: String,
    @SerialName("fixture_id") val fixtureId: String,
    @SerialName("fixture_type") val fixtureType: String,
    val description: String,
    @SerialName("minimum_landmark_count") val minimumLandmarkCount: Int,
    val cases: List<FeatureGeometryCase>,
)

@Serializable
private data class FeatureGeometryCase(
    @SerialName("case_id") val caseId: String,
    @SerialName("image_width") val imageWidth: Int,
    @SerialName("image_height") val imageHeight: Int,
    val landmarks: List<FixtureLandmark>,
    val expected: ExpectedFeatureMetrics,
)

@Serializable
private data class FixtureLandmark(
    val index: Int,
    val x: Double,
    val y: Double,
    val z: Double,
)

@Serializable
private data class ExpectedFeatureMetrics(
    @SerialName("left_ear") val leftEar: Double,
    @SerialName("right_ear") val rightEar: Double,
    @SerialName("average_ear") val averageEar: Double,
    val mor: Double,
)
