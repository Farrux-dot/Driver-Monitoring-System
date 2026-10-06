"""Explainable combination of Phase 4, 5, and 7 temporal observations."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum

from dms.features.mouth_analysis import YawnStatus
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.drowsiness import DrowsinessObservation, DrowsinessState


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


class RiskEngine:
    """Apply documented precedence rules to temporal component observations."""

    def evaluate(self, *, drowsiness: DrowsinessObservation,
                 distraction: DistractionObservation, yawn: YawnStatus) -> RiskAssessment:
        """Return an explainable prototype risk assessment for the current frame."""
        if distraction.attention_state is AttentionState.FACE_NOT_DETECTED:
            return RiskAssessment(RiskLevel.FACE_NOT_DETECTED, ("sustained_face_absence",))

        drowsiness_elevated = drowsiness.state is DrowsinessState.ELEVATED
        drowsiness_high = drowsiness.state is DrowsinessState.HIGH
        looking_away = distraction.attention_state is AttentionState.LOOKING_AWAY
        yawn_support = yawn.sustained_yawn_observed

        if drowsiness_high:
            return RiskAssessment(RiskLevel.HIGH_RISK, self._reasons("high_drowsiness", yawn_support))
        if drowsiness_elevated and looking_away:
            return RiskAssessment(RiskLevel.HIGH_RISK,
                                  self._reasons("elevated_drowsiness", yawn_support, "looking_away"))
        if drowsiness_elevated:
            return RiskAssessment(RiskLevel.DROWSY, self._reasons("elevated_drowsiness", yawn_support))
        if looking_away:
            return RiskAssessment(RiskLevel.DISTRACTED, ("looking_away",))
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
