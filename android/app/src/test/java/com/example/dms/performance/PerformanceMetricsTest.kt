package com.example.dms.performance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PerformanceMetricsTest {
    @Test
    fun cpuUsageUsesProcessTimeOverWallTime() {
        val estimator = ProcessCpuUsageEstimator()

        assertNull(estimator.update(wallTimeMs = 1_000, processCpuTimeMs = 100))
        assertEquals(40.0, estimator.update(wallTimeMs = 2_000, processCpuTimeMs = 500)!!, 0.001)
    }

    @Test
    fun frameGapEstimatorCountsOnlyLargeNominalGaps() {
        val estimator = FrameGapEstimator(nominalFramesPerSecond = 30.0)

        estimator.record(0)
        estimator.record(33_333_333)
        estimator.record(66_666_666)
        assertEquals(0, estimator.estimatedSkippedFrames)

        estimator.record(166_666_666)
        assertEquals(2, estimator.estimatedSkippedFrames)
    }

    @Test
    fun backwardTimestampDoesNotCreateFalseSkips() {
        val estimator = FrameGapEstimator()
        estimator.record(1_000_000_000)

        assertEquals(0, estimator.record(500_000_000))
    }

    @Test
    fun captureToDecisionLatencyRequiresSaneSharedTimeBase() {
        assertEquals(
            42.0,
            captureToDecisionLatencyMs(1_042_000_000, 1_000_000_000)!!,
            0.001,
        )
        assertNull(captureToDecisionLatencyMs(1_000, 2_000))
        assertNull(captureToDecisionLatencyMs(20_000_000_000, 0))
    }
}
