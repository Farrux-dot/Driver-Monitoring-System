package com.example.dms.core.alerts

import com.example.dms.core.contracts.RiskState
import com.example.dms.core.monitoring.RiskAssessment

enum class AlertLevel(val value: Int) {
    NONE(0),
    VISUAL(1),
    AUDIO(2),
    PERSISTENT(3),
}

data class AlertConfig(
    val audioEscalationDelaySeconds: Double = 3.0,
    val level2AudioCooldownSeconds: Double = 10.0,
    val level3AudioCooldownSeconds: Double = 4.0,
) {
    init {
        require(
            minOf(
                audioEscalationDelaySeconds,
                level2AudioCooldownSeconds,
                level3AudioCooldownSeconds,
            ) > 0.0,
        ) { "Alert timing thresholds must be positive." }
    }
}

data class AlertDecision(
    val level: AlertLevel,
    val message: String,
    val showVisual: Boolean,
    val emitAudio: Boolean,
    val cancelActiveOutput: Boolean = false,
)

/** Stateful timing policy with no Android UI, audio, or vibration dependency. */
class AlertManager(
    private val config: AlertConfig = AlertConfig(),
) {
    private var activeRisk: RiskState? = null
    private var activeSince: Double? = null
    private var lastAudioTimestamp: Double? = null
    private var lastTimestamp: Double? = null
    private var lastLevel = AlertLevel.NONE

    fun update(assessment: RiskAssessment, timestampSeconds: Double): AlertDecision {
        requireMonotonic(timestampSeconds, lastTimestamp)
        lastTimestamp = timestampSeconds

        if (
            assessment.riskState in NON_ALERTING_STATES ||
            !assessment.activeWarningRequired
        ) {
            activeRisk = null
            activeSince = null
            return decision(AlertLevel.NONE, "", false, false)
        }

        val changedRisk = assessment.riskState != activeRisk
        if (changedRisk) {
            activeRisk = assessment.riskState
            activeSince = timestampSeconds
        }

        val level = levelFor(assessment.riskState, timestampSeconds)
        val escalation = changedRisk && level >= AlertLevel.AUDIO
        val cooldown = if (level == AlertLevel.PERSISTENT) {
            config.level3AudioCooldownSeconds
        } else {
            config.level2AudioCooldownSeconds
        }
        val audioDue = lastAudioTimestamp == null ||
            timestampSeconds - requireNotNull(lastAudioTimestamp) >= cooldown
        val emitAudio = level >= AlertLevel.AUDIO && (escalation || audioDue)
        if (emitAudio) lastAudioTimestamp = timestampSeconds

        return decision(
            level = level,
            message = messageFor(assessment.riskState),
            showVisual = true,
            emitAudio = emitAudio,
        )
    }

    private fun decision(
        level: AlertLevel,
        message: String,
        showVisual: Boolean,
        emitAudio: Boolean,
    ): AlertDecision {
        val cancelActiveOutput = lastLevel >= AlertLevel.AUDIO && level < AlertLevel.AUDIO
        lastLevel = level
        return AlertDecision(level, message, showVisual, emitAudio, cancelActiveOutput)
    }

    private fun levelFor(riskState: RiskState, timestampSeconds: Double): AlertLevel {
        if (riskState == RiskState.HIGH_RISK) return AlertLevel.PERSISTENT
        return if (timestampSeconds - requireNotNull(activeSince) >=
            config.audioEscalationDelaySeconds
        ) {
            AlertLevel.AUDIO
        } else {
            AlertLevel.VISUAL
        }
    }

    private fun messageFor(riskState: RiskState): String = when (riskState) {
        RiskState.DISTRACTED -> "Driver attention observation: head turned away"
        RiskState.DROWSY -> "Driver drowsiness observation: sustained eye-closure pattern"
        RiskState.HIGH_RISK -> "High-risk driver-state observation"
        RiskState.FACE_NOT_DETECTED -> "Driver face not detected"
        else -> "Driver monitoring observation"
    }

    private companion object {
        val NON_ALERTING_STATES = setOf(RiskState.NORMAL, RiskState.MONITORING_LIMITED)
    }
}

data class AlertDisplayState(
    val level: AlertLevel,
    val message: String,
    val visible: Boolean,
    val isHeld: Boolean,
)

/** Retains a cleared visual warning briefly without re-emitting device output. */
class VisualAlertLatch(
    private val holdSeconds: Double = 2.0,
) {
    private var lastAlert: AlertDecision? = null
    private var clearedAt: Double? = null
    private var lastTimestamp: Double? = null

    init {
        require(holdSeconds > 0.0) { "holdSeconds must be positive." }
    }

    fun update(decision: AlertDecision, timestampSeconds: Double): AlertDisplayState {
        requireMonotonic(timestampSeconds, lastTimestamp)
        lastTimestamp = timestampSeconds

        if (decision.showVisual) {
            lastAlert = decision
            clearedAt = null
            return AlertDisplayState(decision.level, decision.message, true, false)
        }

        val previous = lastAlert
            ?: return AlertDisplayState(AlertLevel.NONE, "", false, false)
        val clearTimestamp = clearedAt ?: timestampSeconds.also { clearedAt = it }
        if (timestampSeconds - clearTimestamp < holdSeconds) {
            return AlertDisplayState(previous.level, previous.message, true, true)
        }

        lastAlert = null
        clearedAt = null
        return AlertDisplayState(AlertLevel.NONE, "", false, false)
    }
}

private fun requireMonotonic(timestampSeconds: Double, previous: Double?) {
    require(timestampSeconds.isFinite()) { "timestampSeconds must be finite." }
    require(previous == null || timestampSeconds >= previous) { "Timestamps must be monotonic." }
}
