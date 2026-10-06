"""Unit tests for explicit prototype risk-engine precedence rules."""

from dms.features.mouth_analysis import MouthState, YawnStatus
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.drowsiness import DrowsinessObservation, DrowsinessState
from dms.monitoring.risk_engine import RiskEngine, RiskLevel


def _drowsiness(state: DrowsinessState) -> DrowsinessObservation:
    return DrowsinessObservation(state, None, None, 20.0, 0.5, 0.0)


def _distraction(state: AttentionState) -> DistractionObservation:
    return DistractionObservation(state, 0.0, 0.0, None)


def _yawn(sustained: bool = False) -> YawnStatus:
    return YawnStatus(MouthState.OPEN if sustained else MouthState.CLOSED, 2.0 if sustained else 0.0,
                      0, None, sustained)


def test_face_not_detected_has_highest_precedence() -> None:
    assessment = RiskEngine().evaluate(drowsiness=_drowsiness(DrowsinessState.HIGH),
                                       distraction=_distraction(AttentionState.FACE_NOT_DETECTED), yawn=_yawn())

    assert assessment.risk_level is RiskLevel.FACE_NOT_DETECTED


def test_high_drowsiness_and_combined_signals_become_high_risk() -> None:
    engine = RiskEngine()
    high = engine.evaluate(drowsiness=_drowsiness(DrowsinessState.HIGH),
                           distraction=_distraction(AttentionState.FORWARD), yawn=_yawn())
    combined = engine.evaluate(drowsiness=_drowsiness(DrowsinessState.ELEVATED),
                               distraction=_distraction(AttentionState.LOOKING_AWAY), yawn=_yawn(True))

    assert high.risk_level is RiskLevel.HIGH_RISK
    assert combined.risk_level is RiskLevel.HIGH_RISK
    assert combined.reasons == ("elevated_drowsiness", "looking_away", "sustained_mouth_opening")


def test_individual_drowsiness_and_distraction_rules() -> None:
    engine = RiskEngine()

    assert engine.evaluate(drowsiness=_drowsiness(DrowsinessState.ELEVATED),
                           distraction=_distraction(AttentionState.FORWARD), yawn=_yawn()).risk_level is RiskLevel.DROWSY
    assert engine.evaluate(drowsiness=_drowsiness(DrowsinessState.NORMAL),
                           distraction=_distraction(AttentionState.LOOKING_AWAY), yawn=_yawn()).risk_level is RiskLevel.DISTRACTED


def test_insufficient_data_and_normal_are_distinguished() -> None:
    engine = RiskEngine()

    assert engine.evaluate(drowsiness=_drowsiness(DrowsinessState.INSUFFICIENT_DATA),
                           distraction=_distraction(AttentionState.FORWARD), yawn=_yawn()).risk_level is RiskLevel.MONITORING_LIMITED
    assert engine.evaluate(drowsiness=_drowsiness(DrowsinessState.NORMAL),
                           distraction=_distraction(AttentionState.FORWARD), yawn=_yawn()).risk_level is RiskLevel.NORMAL
