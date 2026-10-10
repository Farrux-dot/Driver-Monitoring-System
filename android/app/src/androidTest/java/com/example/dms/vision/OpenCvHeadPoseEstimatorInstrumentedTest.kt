package com.example.dms.vision

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.dms.core.features.NormalizedLandmark
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenCvHeadPoseEstimatorInstrumentedTest {
    @Test
    fun projectedKnownPosesMatchDesktopSolvePnpOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = JSONObject(
            context.assets.open("fixtures/head_pose_projection_v1.json")
                .bufferedReader()
                .use { it.readText() },
        )
        val frame = fixture.getJSONObject("frame")
        val width = frame.getInt("width")
        val height = frame.getInt("height")
        val estimator = OpenCvHeadPoseEstimator()
        val cases = fixture.getJSONArray("cases")

        repeat(cases.length()) { caseIndex ->
            val testCase = cases.getJSONObject(caseIndex)
            val landmarks = MutableList(REQUIRED_LANDMARK_COUNT) {
                NormalizedLandmark(0.0, 0.0, 0.0)
            }
            val points = testCase.getJSONArray("landmarks")
            repeat(points.length()) { pointIndex ->
                val point = points.getJSONObject(pointIndex)
                landmarks[point.getInt("index")] = NormalizedLandmark(
                    x = point.getDouble("x"),
                    y = point.getDouble("y"),
                    z = 0.0,
                )
            }
            val actual = estimator.estimate(landmarks, width, height)
            val expected = testCase.getJSONObject("expected")
            val caseId = testCase.getString("case_id")

            assertEquals(caseId, expected.getDouble("yaw"), actual.yawDegrees, PNP_TOLERANCE_DEGREES)
            assertEquals(caseId, expected.getDouble("pitch"), actual.pitchDegrees, PNP_TOLERANCE_DEGREES)
            assertEquals(caseId, expected.getDouble("roll"), actual.rollDegrees, PNP_TOLERANCE_DEGREES)
            if (caseId == "forward") {
                assertTrue("Forward pitch must not be near 180°", kotlin.math.abs(actual.pitchDegrees) < 1.0)
            }
        }
    }

    private companion object {
        const val REQUIRED_LANDMARK_COUNT = 292
        const val PNP_TOLERANCE_DEGREES = 1.0
    }
}
