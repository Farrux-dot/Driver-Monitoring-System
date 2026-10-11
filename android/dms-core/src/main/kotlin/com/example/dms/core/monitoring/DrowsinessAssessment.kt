package com.example.dms.core.monitoring

import com.example.dms.core.contracts.DrowsinessState

/** Desktop-parity drowsiness score configuration. */
data class DrowsinessAssessmentConfig(
    val elevatedPerclosThreshold: Double = 0.25,
    val highPerclosThreshold: Double = 0.40,
    val prolongedClosureReferenceSeconds: Double = 1.50,
    val perclosScoreWeight: Double = 0.70,
    val closureScoreWeight: Double = 0.30,
    val elevatedScoreThreshold: Double = 35.0,
    val highScoreThreshold: Double = 65.0,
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
    }
}

data class DrowsinessObservation(
    val state: DrowsinessState,
    val score: Double?,
    val perclos: Double?,
    val observedSeconds: Double,
    val coverage: Double,
    val currentClosureSeconds: Double,
)

/** Converts Milestone 6 temporal observations into the approved Desktop score. */
class DrowsinessAssessor(
    private val config: DrowsinessAssessmentConfig = DrowsinessAssessmentConfig(),
) {
    fun evaluate(observation: DriverTemporalObservation): DrowsinessObservation {
        val perclos = observation.perclos.perclos
        if (perclos == null) {
            return DrowsinessObservation(
                state = DrowsinessState.INSUFFICIENT_DATA,
                score = null,
                perclos = null,
                observedSeconds = observation.perclos.observedSeconds,
                coverage = observation.perclos.coverage,
                currentClosureSeconds = observation.eye.eyeClosureDurationSeconds,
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
        val state = when {
            score >= config.highScoreThreshold -> DrowsinessState.HIGH
            score >= config.elevatedScoreThreshold -> DrowsinessState.ELEVATED
            else -> DrowsinessState.NORMAL
        }
        return DrowsinessObservation(
            state = state,
            score = score,
            perclos = perclos,
            observedSeconds = observation.perclos.observedSeconds,
            coverage = observation.perclos.coverage,
            currentClosureSeconds = observation.eye.eyeClosureDurationSeconds,
        )
    }

    private fun normalize(value: Double, lower: Double, upper: Double): Double =
        ((value - lower) / (upper - lower)).coerceIn(0.0, 1.0)
}
