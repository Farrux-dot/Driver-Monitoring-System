package com.example.dms.performance

import kotlin.math.roundToLong

/** Estimates process CPU use from monotonic wall time and process CPU time. */
internal class ProcessCpuUsageEstimator {
    private var previousWallTimeMs: Long? = null
    private var previousCpuTimeMs: Long? = null

    fun update(wallTimeMs: Long, processCpuTimeMs: Long): Double? {
        require(wallTimeMs >= 0) { "wallTimeMs must not be negative" }
        require(processCpuTimeMs >= 0) { "processCpuTimeMs must not be negative" }

        val previousWall = previousWallTimeMs
        val previousCpu = previousCpuTimeMs
        previousWallTimeMs = wallTimeMs
        previousCpuTimeMs = processCpuTimeMs

        if (previousWall == null || previousCpu == null) return null
        val elapsedWall = wallTimeMs - previousWall
        val elapsedCpu = processCpuTimeMs - previousCpu
        if (elapsedWall <= 0 || elapsedCpu < 0) return null
        return elapsedCpu * 100.0 / elapsedWall
    }
}

/**
 * Estimates frames discarded before analysis from gaps in camera timestamps.
 *
 * CameraX does not expose an authoritative discard counter for
 * STRATEGY_KEEP_ONLY_LATEST. This estimate assumes the configured nominal
 * camera rate and is deliberately reported as an estimate.
 */
internal class FrameGapEstimator(
    nominalFramesPerSecond: Double = 30.0,
    private val gapTolerance: Double = 1.5,
) {
    private val nominalIntervalNanos = 1_000_000_000.0 / nominalFramesPerSecond
    private var previousTimestampNanos: Long? = null

    var estimatedSkippedFrames: Long = 0
        private set

    init {
        require(nominalFramesPerSecond > 0.0) { "nominalFramesPerSecond must be positive" }
        require(gapTolerance >= 1.0) { "gapTolerance must be at least one" }
    }

    fun record(timestampNanos: Long): Long {
        require(timestampNanos >= 0) { "timestampNanos must not be negative" }
        val previous = previousTimestampNanos
        previousTimestampNanos = timestampNanos
        if (previous == null || timestampNanos <= previous) return estimatedSkippedFrames

        val gap = timestampNanos - previous
        if (gap < nominalIntervalNanos * gapTolerance) return estimatedSkippedFrames

        val representedIntervals = (gap / nominalIntervalNanos).roundToLong().coerceAtLeast(1)
        estimatedSkippedFrames += (representedIntervals - 1).coerceAtLeast(0)
        return estimatedSkippedFrames
    }
}

/** Returns capture-to-decision age only when both timestamps share a sane time base. */
internal fun captureToDecisionLatencyMs(
    decisionTimestampNanos: Long,
    frameTimestampNanos: Long,
    maximumSaneLatencyMs: Double = 10_000.0,
): Double? {
    if (decisionTimestampNanos < 0 || frameTimestampNanos < 0) return null
    val elapsedNanos = decisionTimestampNanos - frameTimestampNanos
    if (elapsedNanos < 0) return null
    val elapsedMs = elapsedNanos / 1_000_000.0
    return elapsedMs.takeIf { it <= maximumSaneLatencyMs }
}
