package com.example.dms.core.monitoring

import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.RiskState

data class RiskConfig(
    val continuousLookingAwayHighRiskSeconds: Double = 10.0,
) {
    init {
        require(continuousLookingAwayHighRiskSeconds > 0.0) {
            "continuousLookingAwayHighRiskSeconds must be positive."
        }
    }
}

data class RiskAssessment(
    val riskState: RiskState,
    val reasons: List<String>,
    val activeWarningRequired: Boolean = true,
)

/** Pure Kotlin port of the approved Desktop risk precedence and reason codes. */
class RiskEngine(
    private val config: RiskConfig = RiskConfig(),
) {
    fun evaluate(
        drowsiness: DrowsinessObservation,
        distraction: DistractionObservation,
        yawn: YawnStatus,
    ): RiskAssessment {
        if (distraction.attentionState == AttentionState.FACE_NOT_DETECTED) {
            return RiskAssessment(RiskState.FACE_NOT_DETECTED, listOf("sustained_face_absence"))
        }

        val drowsinessElevated = drowsiness.state == DrowsinessState.ELEVATED
        val drowsinessHigh = drowsiness.state == DrowsinessState.HIGH
        val lookingAway = distraction.attentionState == AttentionState.LOOKING_AWAY
        val prolongedLookingAway = lookingAway &&
            distraction.lookingAwayDurationSeconds >=
            config.continuousLookingAwayHighRiskSeconds
        val yawnSupport = yawn.sustainedYawnObserved

        return when {
            drowsinessHigh -> RiskAssessment(
                RiskState.HIGH_RISK,
                reasons(
                    "high_drowsiness",
                    yawnSupport,
                    when {
                        drowsiness.currentProlongedClosure -> "current_prolonged_eye_closure"
                        drowsiness.recoveryPhase == DrowsinessRecoveryPhase.CONFIRMING_OPEN ->
                            "confirming_eye_reopening"
                        else -> null
                    },
                ),
            )
            prolongedLookingAway -> RiskAssessment(
                RiskState.HIGH_RISK,
                listOf("continuous_looking_away"),
            )
            drowsinessElevated && lookingAway -> RiskAssessment(
                RiskState.HIGH_RISK,
                reasons(
                    if (
                        drowsiness.recoveryPhase ==
                        DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY
                    ) {
                        "historical_perclos_evidence"
                    } else {
                        "elevated_drowsiness"
                    },
                    yawnSupport,
                    "looking_away",
                ),
            )
            drowsinessElevated -> RiskAssessment(
                RiskState.DROWSY,
                reasons(
                    if (
                        drowsiness.recoveryPhase ==
                        DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY
                    ) {
                        "historical_perclos_evidence"
                    } else {
                        "elevated_drowsiness"
                    },
                    yawnSupport,
                ),
                activeWarningRequired =
                    drowsiness.recoveryPhase !=
                    DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY || yawnSupport,
            )
            lookingAway -> RiskAssessment(RiskState.DISTRACTED, listOf("looking_away"))
            drowsiness.state == DrowsinessState.INSUFFICIENT_DATA -> RiskAssessment(
                RiskState.MONITORING_LIMITED,
                listOf("insufficient_eye_data"),
            )
            distraction.attentionState in LIMITED_ATTENTION_STATES -> RiskAssessment(
                RiskState.MONITORING_LIMITED,
                listOf(distraction.attentionState.name.lowercase()),
            )
            else -> RiskAssessment(RiskState.NORMAL, emptyList())
        }
    }

    private fun reasons(primary: String, yawnSupport: Boolean, extra: String? = null): List<String> =
        buildList {
            add(primary)
            if (extra != null) add(extra)
            if (yawnSupport) add("sustained_mouth_opening")
        }

    private companion object {
        val LIMITED_ATTENTION_STATES = setOf(
            AttentionState.BRIEF_FACE_LOSS,
            AttentionState.POSE_UNAVAILABLE,
        )
    }
}
