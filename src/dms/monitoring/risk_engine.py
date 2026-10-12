"""Explainable combination of Phase 4, 5, and 7 temporal observations."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum

from dms.features.mouth_analysis import YawnStatus
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.drowsiness import (
    DrowsinessObservation,
    DrowsinessRecoveryPhase,
    DrowsinessState,
)


class RiskLevel(str, Enum):
    """Prototype risk levels; none is a certified or medical conclusion."""

    NORMAL = "normal"
    MONITORING_LIMITED = "monitoring_limited"
    DISTRACTED = "distracted"
    DROWSY = "drowsy"
    HIGH_RISK = "high_risk"
    FACE_NOT_DETECTED = "face_not_detected"


@dataclass(frozen=True)
class RiskAssessment:
    """Risk level with the exact observations that produced it."""

    risk_level: RiskLevel
    reasons: tuple[str, ...]
    active_warning_required: bool = True


class RiskEngine:
    """Apply documented precedence rules to temporal component observations."""

    def __init__(self, *, continuous_looking_away_high_risk_seconds: float = 10.0,
                 historical_perclos_risk_hold_seconds: float = 2.0) -> None:
        if continuous_looking_away_high_risk_seconds <= 0:
            raise ValueError("continuous_looking_away_high_risk_seconds must be positive.")
        if historical_perclos_risk_hold_seconds < 0:
            raise ValueError("historical_perclos_risk_hold_seconds cannot be negative.")
        self._continuous_looking_away_high_risk_seconds = continuous_looking_away_high_risk_seconds
        self._historical_perclos_risk_hold_seconds = historical_perclos_risk_hold_seconds

    def evaluate(self, *, drowsiness: DrowsinessObservation,
                 distraction: DistractionObservation, yawn: YawnStatus) -> RiskAssessment:
        """Return an explainable prototype risk assessment for the current frame."""
        if distraction.attention_state is AttentionState.FACE_NOT_DETECTED:
            return RiskAssessment(RiskLevel.FACE_NOT_DETECTED, ("sustained_face_absence",))

        drowsiness_elevated = drowsiness.state is DrowsinessState.ELEVATED
        drowsiness_high = drowsiness.state is DrowsinessState.HIGH
        looking_away = distraction.attention_state is AttentionState.LOOKING_AWAY
        prolonged_looking_away = (
            looking_away
            and distraction.looking_away_duration_seconds >= self._continuous_looking_away_high_risk_seconds
        )
        yawn_support = yawn.sustained_yawn_observed
        historical_only = (
            drowsiness.recovery_phase
            is DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY
        )
        current_perclos_only = (
            drowsiness.recovery_phase is DrowsinessRecoveryPhase.PERCLOS_ONLY
        )
        perclos_only = historical_only or current_perclos_only
        historical_risk_expired = (
            historical_only
            and drowsiness.historical_recovery_seconds
            >= self._historical_perclos_risk_hold_seconds
        )

        if drowsiness_high:
            detail = None
            if drowsiness.current_prolonged_closure:
                detail = "current_prolonged_eye_closure"
            elif drowsiness.recovery_phase is DrowsinessRecoveryPhase.CONFIRMING_OPEN:
                detail = "confirming_eye_reopening"
            return RiskAssessment(
                RiskLevel.HIGH_RISK,
                self._reasons("high_drowsiness", yawn_support, detail),
            )
        if prolonged_looking_away:
            return RiskAssessment(RiskLevel.HIGH_RISK, ("continuous_looking_away",))
        if drowsiness_elevated and looking_away and (
            (not perclos_only or yawn_support)
            and (not historical_risk_expired or yawn_support)
        ):
            reason = "historical_perclos_evidence" if perclos_only else "elevated_drowsiness"
            return RiskAssessment(RiskLevel.HIGH_RISK,
                                  self._reasons(reason, yawn_support, "looking_away"))
        if looking_away:
            return RiskAssessment(RiskLevel.DISTRACTED, ("looking_away",))
        if drowsiness_elevated:
            if (current_perclos_only or historical_risk_expired) and not yawn_support:
                return RiskAssessment(RiskLevel.NORMAL, (), active_warning_required=False)
            reason = "historical_perclos_evidence" if perclos_only else "elevated_drowsiness"
            return RiskAssessment(
                RiskLevel.DROWSY,
                self._reasons(reason, yawn_support),
                active_warning_required=not perclos_only or yawn_support,
            )
        if drowsiness.state is DrowsinessState.INSUFFICIENT_DATA:
            return RiskAssessment(RiskLevel.MONITORING_LIMITED, ("insufficient_eye_data",))
        if distraction.attention_state in (AttentionState.BRIEF_FACE_LOSS, AttentionState.POSE_UNAVAILABLE):
            return RiskAssessment(RiskLevel.MONITORING_LIMITED, (distraction.attention_state.value,))
        return RiskAssessment(RiskLevel.NORMAL, ())

    @staticmethod
    def _reasons(primary: str, yawn_support: bool, extra: str | None = None) -> tuple[str, ...]:
        reasons = [primary]
        if extra is not None:
            reasons.append(extra)
        if yawn_support:
            reasons.append("sustained_mouth_opening")
        return tuple(reasons)
