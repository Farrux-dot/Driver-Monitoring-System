package com.example.dms.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameRateEstimatorTest {
    @Test
    fun estimatesFramesPerSecondFromMonotonicTimestamps() {
        val estimator = FrameRateEstimator()

        estimator.record(0L)
        estimator.record(500_000_000L)
        val fps = estimator.record(1_000_000_000L)

        assertEquals(2.0, fps, 0.001)
    }

    @Test
    fun removesSamplesOutsideRollingWindow() {
        val estimator = FrameRateEstimator(windowNanos = 1_000_000_000L)

        estimator.record(0L)
        estimator.record(500_000_000L)
        val fps = estimator.record(1_500_000_000L)

        assertEquals(1.0, fps, 0.001)
    }

    @Test
    fun resetsWhenTimestampMovesBackwards() {
        val estimator = FrameRateEstimator()

        estimator.record(2_000_000_000L)
        val fps = estimator.record(1_000_000_000L)

        assertEquals(0.0, fps, 0.001)
    }

    @Test
    fun swapsDimensionsForQuarterTurnRotation() {
        assertEquals(
            FrameDimensions(width = 720, height = 1280),
            orientedFrameDimensions(width = 1280, height = 720, rotationDegrees = 90),
        )
    }

    @Test
    fun preservesDimensionsForHalfTurnRotation() {
        assertEquals(
            FrameDimensions(width = 1280, height = 720),
            orientedFrameDimensions(width = 1280, height = 720, rotationDegrees = 180),
        )
    }
}
