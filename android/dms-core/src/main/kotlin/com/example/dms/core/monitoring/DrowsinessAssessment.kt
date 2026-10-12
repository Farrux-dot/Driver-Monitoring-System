package com.example.dms.core.monitoring

import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.EyeState

/** Desktop-parity drowsiness score configuration. */
data class DrowsinessAssessmentConfig(
    val elevatedPerclosThreshold: Double = 0.25,
    val highPerclosThreshold: Double = 0.40,
    val prolongedClosureReferenceSeconds: Double = 1.50,
    val perclosScoreWeight: Double = 0.70,
    val closureScoreWeight: Double = 0.30,
    val elevatedScoreThreshold: Double = 35.0,
    val highScoreThreshold: Double = 65.0,
    val confirmedOpenRecoverySeconds: Double = 1.0,
) {
    init {
        require(elevatedPerclosThreshold in 0.0..1.0)
        require(highPerclosThreshold in 0.0..1.0)
        require(elevatedPerclosThreshold < highPerclosThreshold) {
            "PERCLOS thresholds must satisfy elevated < high."
        }
        require(prolongedClosureReferenceSeconds > 0.0)
        require(perclosScoreWeight >= 0.0 && closureScoreWeight >= 0.0)
        require(kotlin.math.abs(perclosScoreWeight + closureScoreWeight - 1.0) < 1e-12) {
            "Drowsiness score weights must sum to one."
        }
        require(elevatedScoreThreshold in 0.0..100.0)
        require(highScoreThreshold in 0.0..100.0)
        require(elevatedScoreThreshold < highScoreThreshold) {
            "Score thresholds must satisfy elevated < high."
        }
        require(confirmedOpenRecoverySeconds > 0.0) {
            "confirmedOpenRecoverySeconds must be positive."
        }
    }
}

enum class DrowsinessRecoveryPhase {
    NONE,
    CONFIRMING_OPEN,
    PERCLOS_ONLY,
    HISTORICAL_PERCLOS_ONLY,
}

data class DrowsinessObservation(
    val state: DrowsinessState,
    val score: Double?,
    val perclos: Double?,
    val observedSeconds: Double,
    val coverage: Double,
    val currentClosureSeconds: Double,
    val currentProlongedClosure: Boolean = false,
    val historicalPerclosState: DrowsinessState = DrowsinessState.NORMAL,
    val recoveryPhase: DrowsinessRecoveryPhase = DrowsinessRecoveryPhase.NONE,
    val confirmedOpenSeconds: Double = 0.0,
    val historicalRecoverySeconds: Double = 0.0,
)

/** Converts Milestone 6 temporal observations into the approved Desktop score. */
class DrowsinessAssessor(
    private val config: DrowsinessAssessmentConfig = DrowsinessAssessmentConfig(),
) {
    private var acuteHighActive = false
    private var historicalRecoveryActive = false
    private var historicalRecoveryStartedAt: Double? = null
    private var openSince: Double? = null
    private var lastTimestamp: Double? = null

    fun evaluate(
        observation: DriverTemporalObservation,
        timestampSeconds: Double,
    ): DrowsinessObservation {
        require(timestampSeconds.isFinite()) { "timestampSeconds must be finite." }
        require(lastTimestamp == null || timestampSeconds >= requireNotNull(lastTimestamp)) {
            "Timestamps must be monotonic."
        }
        lastTimestamp = timestampSeconds

        val perclos = observation.perclos.perclos
        if (perclos == null) {
            return DrowsinessObservation(
                state = DrowsinessState.INSUFFICIENT_DATA,
                score = null,
                perclos = null,
                observedSeconds = observation.perclos.observedSeconds,
                coverage = observation.perclos.coverage,
                currentClosureSeconds = observation.eye.eyeClosureDurationSeconds,
                currentProlongedClosure = observation.eye.prolongedEyeClosure,
            )
        }
        require(perclos in 0.0..1.0) { "PERCLOS must be in [0, 1]." }

        val perclosComponent = normalize(
            perclos,
            config.elevatedPerclosThreshold,
            config.highPerclosThreshold,
        )
        val closureComponent = (
            observation.eye.eyeClosureDurationSeconds /
                config.prolongedClosureReferenceSeconds
            ).coerceIn(0.0, 1.0)
        val score = 100.0 * (
            config.perclosScoreWeight * perclosComponent +
                config.closureScoreWeight * closureComponent
            )
        val rawState = stateForScore(score)
        val historicalPerclosState = stateForScore(
            100.0 * config.perclosScoreWeight * perclosComponent,
        )
        val currentProlongedClosure = observation.eye.prolongedEyeClosure

        if (currentProlongedClosure && rawState == DrowsinessState.HIGH) {
            acuteHighActive = true
            historicalRecoveryActive = false
            historicalRecoveryStartedAt = null
            openSince = null
        }

        var recoveryPhase = DrowsinessRecoveryPhase.NONE
        var confirmedOpenSeconds = 0.0
        val state = if (acuteHighActive) {
            when (observation.eye.eyeState) {
                EyeState.OPEN -> {
                    val start = openSince ?: timestampSeconds.also { openSince = it }
                    confirmedOpenSeconds = timestampSeconds - start
                    if (confirmedOpenSeconds >= config.confirmedOpenRecoverySeconds) {
                        acuteHighActive = false
                        openSince = null
                        historicalRecoveryActive =
                            historicalPerclosState != DrowsinessState.NORMAL
                        historicalRecoveryStartedAt = if (historicalRecoveryActive) {
                            timestampSeconds
                        } else {
                            null
                        }
                        recoveryPhase = historicalRecoveryPhase(historicalPerclosState)
                        capHistoricalHigh(rawState)
                    } else {
                        recoveryPhase = DrowsinessRecoveryPhase.CONFIRMING_OPEN
                        DrowsinessState.HIGH
                    }
                }
                EyeState.CLOSED,
                EyeState.UNKNOWN,
                -> {
                    openSince = null
                    DrowsinessState.HIGH
                }
            }
        } else {
            openSince = null
            if (historicalRecoveryActive && historicalPerclosState == DrowsinessState.NORMAL) {
                historicalRecoveryActive = false
                historicalRecoveryStartedAt = null
            }
            if (historicalRecoveryActive) {
                recoveryPhase = DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY
                capHistoricalHigh(rawState)
            } else if (
                !currentProlongedClosure &&
                rawState != DrowsinessState.NORMAL
            ) {
                // Rolling PERCLOS remains available as fatigue-supporting
                // evidence, but it is not the same observation as an active,
                // continuous prolonged closure. In particular, separate
                // normal blinks must not enter the acute HIGH recovery path.
                recoveryPhase = DrowsinessRecoveryPhase.PERCLOS_ONLY
                capHistoricalHigh(rawState)
            } else {
                rawState
            }
        }
        return DrowsinessObservation(
            state = state,
            score = score,
            perclos = perclos,
            observedSeconds = observation.perclos.observedSeconds,
            coverage = observation.perclos.coverage,
            currentClosureSeconds = observation.eye.eyeClosureDurationSeconds,
            currentProlongedClosure = currentProlongedClosure,
            historicalPerclosState = historicalPerclosState,
            recoveryPhase = recoveryPhase,
            confirmedOpenSeconds = confirmedOpenSeconds,
            historicalRecoverySeconds = historicalRecoveryStartedAt?.let {
                timestampSeconds - it
            } ?: 0.0,
        )
    }

    private fun stateForScore(score: Double): DrowsinessState = when {
        score >= config.highScoreThreshold -> DrowsinessState.HIGH
        score >= config.elevatedScoreThreshold -> DrowsinessState.ELEVATED
        else -> DrowsinessState.NORMAL
    }

    private fun capHistoricalHigh(state: DrowsinessState): DrowsinessState =
        if (state == DrowsinessState.HIGH) DrowsinessState.ELEVATED else state

    private fun historicalRecoveryPhase(state: DrowsinessState): DrowsinessRecoveryPhase =
        if (state == DrowsinessState.NORMAL) {
            DrowsinessRecoveryPhase.NONE
        } else {
            DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY
        }

    private fun normalize(value: Double, lower: Double, upper: Double): Double =
        ((value - lower) / (upper - lower)).coerceIn(0.0, 1.0)
}
