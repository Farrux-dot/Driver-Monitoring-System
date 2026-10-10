package com.example.dms.core.monitoring

import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.MouthState

/** Desktop-parity thresholds for Android Milestone 6. */
data class TemporalMonitoringConfig(
    val closedEarThreshold: Double = 0.21,
    val minimumBlinkDurationSeconds: Double = 0.05,
    val prolongedEyeClosureSeconds: Double = 0.80,
    val openMorThreshold: Double = 0.35,
    val minimumYawnDurationSeconds: Double = 1.50,
    val perclosWindowSeconds: Double = 60.0,
    val minimumPerclosObservedSeconds: Double = 15.0,
) {
    init {
        require(closedEarThreshold > 0.0) { "closedEarThreshold must be positive." }
        require(minimumBlinkDurationSeconds >= 0.0) {
            "minimumBlinkDurationSeconds cannot be negative."
        }
        require(prolongedEyeClosureSeconds > minimumBlinkDurationSeconds) {
            "prolongedEyeClosureSeconds must exceed the minimum blink duration."
        }
        require(openMorThreshold > 0.0) { "openMorThreshold must be positive." }
        require(minimumYawnDurationSeconds > 0.0) {
            "minimumYawnDurationSeconds must be positive."
        }
        require(perclosWindowSeconds > 0.0) { "perclosWindowSeconds must be positive." }
        require(minimumPerclosObservedSeconds > 0.0) {
            "minimumPerclosObservedSeconds must be positive."
        }
        require(minimumPerclosObservedSeconds <= perclosWindowSeconds) {
            "minimumPerclosObservedSeconds must be within the PERCLOS window."
        }
    }
}

data class EyeClosureStatus(
    val eyeState: EyeState,
    val eyeClosureDurationSeconds: Double,
    val blinkCount: Int,
    val lastBlinkDurationSeconds: Double?,
    val prolongedEyeClosure: Boolean,
)

/** Tracks blinks and sustained eye closure from monotonic, elapsed-time samples. */
class EyeClosureTracker(
    private val config: TemporalMonitoringConfig = TemporalMonitoringConfig(),
) {
    private var closedSince: Double? = null
    private var lastTimestamp: Double? = null
    private var blinkCount = 0
    private var lastBlinkDurationSeconds: Double? = null

    fun update(averageEar: Double?, timestampSeconds: Double): EyeClosureStatus {
        requireMonotonicTimestamp(timestampSeconds, lastTimestamp)
        lastTimestamp = timestampSeconds

        if (averageEar == null) {
            closedSince = null
            return status(EyeState.UNKNOWN, 0.0)
        }
        require(averageEar >= 0.0) { "averageEar cannot be negative." }

        if (averageEar < config.closedEarThreshold) {
            val start = closedSince ?: timestampSeconds.also { closedSince = it }
            return status(EyeState.CLOSED, timestampSeconds - start)
        }

        closedSince?.let { start ->
            val duration = timestampSeconds - start
            if (
                duration >= config.minimumBlinkDurationSeconds &&
                duration < config.prolongedEyeClosureSeconds
            ) {
                blinkCount += 1
                lastBlinkDurationSeconds = duration
            }
        }
        closedSince = null
        return status(EyeState.OPEN, 0.0)
    }

    private fun status(eyeState: EyeState, duration: Double) = EyeClosureStatus(
        eyeState = eyeState,
        eyeClosureDurationSeconds = duration,
        blinkCount = blinkCount,
        lastBlinkDurationSeconds = lastBlinkDurationSeconds,
        prolongedEyeClosure = eyeState == EyeState.CLOSED &&
            duration >= config.prolongedEyeClosureSeconds,
    )
}

data class YawnStatus(
    val mouthState: MouthState,
    val mouthOpenDurationSeconds: Double,
    val yawnCount: Int,
    val lastYawnDurationSeconds: Double?,
    val sustainedYawnObserved: Boolean,
)

/** Tracks sustained mouth opening without treating brief speech as a yawn. */
class YawnTracker(
    private val config: TemporalMonitoringConfig = TemporalMonitoringConfig(),
) {
    private var openSince: Double? = null
    private var lastTimestamp: Double? = null
    private var yawnCount = 0
    private var lastYawnDurationSeconds: Double? = null

    fun update(openingRatio: Double?, timestampSeconds: Double): YawnStatus {
        requireMonotonicTimestamp(timestampSeconds, lastTimestamp)
        lastTimestamp = timestampSeconds

        if (openingRatio == null) {
            openSince = null
            return status(MouthState.UNKNOWN, 0.0)
        }
        require(openingRatio >= 0.0) { "openingRatio cannot be negative." }

        if (openingRatio >= config.openMorThreshold) {
            val start = openSince ?: timestampSeconds.also { openSince = it }
            return status(MouthState.OPEN, timestampSeconds - start)
        }

        openSince?.let { start ->
            val duration = timestampSeconds - start
            if (duration >= config.minimumYawnDurationSeconds) {
                yawnCount += 1
                lastYawnDurationSeconds = duration
            }
        }
        openSince = null
        return status(MouthState.CLOSED, 0.0)
    }

    private fun status(mouthState: MouthState, duration: Double) = YawnStatus(
        mouthState = mouthState,
        mouthOpenDurationSeconds = duration,
        yawnCount = yawnCount,
        lastYawnDurationSeconds = lastYawnDurationSeconds,
        sustainedYawnObserved = mouthState == MouthState.OPEN &&
            duration >= config.minimumYawnDurationSeconds,
    )
}

data class PerclosObservation(
    val perclos: Double?,
    val observedSeconds: Double,
    val closedSeconds: Double,
    val coverage: Double,
    val minimumRequiredObservedSeconds: Double,
)

/** Calculates rolling, time-weighted PERCLOS while excluding UNKNOWN intervals. */
class PerclosMonitor(
    private val config: TemporalMonitoringConfig = TemporalMonitoringConfig(),
) {
    private data class EyeSample(val timestampSeconds: Double, val eyeState: EyeState)

    private val samples = ArrayDeque<EyeSample>()
    private var lastTimestamp: Double? = null

    fun update(eyeState: EyeState, timestampSeconds: Double): PerclosObservation {
        requireMonotonicTimestamp(timestampSeconds, lastTimestamp)
        lastTimestamp = timestampSeconds
        samples.addLast(EyeSample(timestampSeconds, eyeState))
        prune(timestampSeconds - config.perclosWindowSeconds)

        val (observedSeconds, closedSeconds) = timeTotals(timestampSeconds)
        val coverage = observedSeconds / config.perclosWindowSeconds
        val perclos = if (observedSeconds < config.minimumPerclosObservedSeconds) {
            null
        } else {
            closedSeconds / observedSeconds
        }
        return PerclosObservation(
            perclos = perclos,
            observedSeconds = observedSeconds,
            closedSeconds = closedSeconds,
            coverage = coverage,
            minimumRequiredObservedSeconds = config.minimumPerclosObservedSeconds,
        )
    }

    private fun prune(windowStart: Double) {
        while (samples.size > 1 && samples[1].timestampSeconds <= windowStart) {
            samples.removeFirst()
        }
    }

    private fun timeTotals(timestampSeconds: Double): Pair<Double, Double> {
        val windowStart = timestampSeconds - config.perclosWindowSeconds
        val ordered = samples.toList()
        var observedSeconds = 0.0
        var closedSeconds = 0.0
        ordered.forEachIndexed { index, current ->
            val followingTimestamp = ordered.getOrNull(index + 1)?.timestampSeconds
                ?: timestampSeconds
            val start = maxOf(current.timestampSeconds, windowStart)
            val duration = maxOf(minOf(followingTimestamp, timestampSeconds) - start, 0.0)
            if (current.eyeState != EyeState.UNKNOWN) {
                observedSeconds += duration
                if (current.eyeState == EyeState.CLOSED) closedSeconds += duration
            }
        }
        return observedSeconds to closedSeconds
    }
}

data class DriverTemporalObservation(
    val eye: EyeClosureStatus,
    val perclos: PerclosObservation,
    val yawn: YawnStatus,
)

/** Runs all Milestone 6 temporal monitors from one shared monotonic timestamp. */
class DriverTemporalMonitor(
    config: TemporalMonitoringConfig = TemporalMonitoringConfig(),
) {
    private val eyeTracker = EyeClosureTracker(config)
    private val perclosMonitor = PerclosMonitor(config)
    private val yawnTracker = YawnTracker(config)

    fun update(
        averageEar: Double?,
        openingRatio: Double?,
        timestampSeconds: Double,
    ): DriverTemporalObservation {
        val eye = eyeTracker.update(averageEar, timestampSeconds)
        return DriverTemporalObservation(
            eye = eye,
            perclos = perclosMonitor.update(eye.eyeState, timestampSeconds),
            yawn = yawnTracker.update(openingRatio, timestampSeconds),
        )
    }
}

private fun requireMonotonicTimestamp(timestampSeconds: Double, previousTimestamp: Double?) {
    require(timestampSeconds.isFinite()) { "timestampSeconds must be finite." }
    require(previousTimestamp == null || timestampSeconds >= previousTimestamp) {
        "Timestamps must be monotonic."
    }
}
