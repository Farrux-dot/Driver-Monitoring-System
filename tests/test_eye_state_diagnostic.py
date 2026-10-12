"""Regression diagnostics for the Android persistent-L3 eye-state defect."""

from __future__ import annotations

import pytest

from dms.alerts.manager import AlertLevel, AlertManager
from dms.alerts.presentation import VisualAlertLatch
from dms.features.eye_analysis import EyeClosureTracker, EyeState
from dms.features.head_pose import HeadPose
from dms.features.mouth_analysis import MouthState, YawnStatus
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.drowsiness import (
    DrowsinessMonitor,
    DrowsinessObservation,
    DrowsinessRecoveryPhase,
    DrowsinessState,
)
from dms.monitoring.risk_engine import RiskEngine, RiskLevel


@pytest.mark.parametrize("fps", [10, 30])
def test_reopening_ends_closure_independently_of_fps(fps: int) -> None:
    tracker = EyeClosureTracker()
    tracker.update(0.30, 0.0)
    for frame in range(1, int(0.6 * fps) + 1):
        tracker.update(0.15, frame / fps)

    reopened = tracker.update(0.30, 0.7)

    assert reopened.eye_state is EyeState.OPEN
    assert reopened.eye_closure_duration_seconds == 0.0
    assert reopened.blink_count == 1
    assert reopened.prolonged_eye_closure is False


def test_missing_landmarks_interrupt_closure_without_inventing_blink() -> None:
    tracker = EyeClosureTracker()
    tracker.update(0.30, 0.0)
    tracker.update(0.15, 0.1)
    tracker.update(0.15, 0.3)

    missing = tracker.update(None, 0.4)
    reopened = tracker.update(0.30, 0.5)

    assert missing.eye_state is EyeState.UNKNOWN
    assert missing.eye_closure_duration_seconds == 0.0
    assert reopened.eye_state is EyeState.OPEN
    assert reopened.blink_count == 0


def test_genuine_evidence_recovery_deescalates_risk_and_alert() -> None:
    engine = RiskEngine()
    manager = AlertManager()
    latch = VisualAlertLatch()
    distraction = DistractionObservation(
        AttentionState.FORWARD, 0.0, 0.0, HeadPose(0.0, 0.0, 0.0)
    )
    yawn = YawnStatus(MouthState.CLOSED, 0.0, 0, None, False)
    high = DrowsinessObservation(DrowsinessState.HIGH, 100.0, 1.0, 20.0, 1 / 3, 0.0)
    normal = DrowsinessObservation(DrowsinessState.NORMAL, 0.0, 0.0, 20.0, 1 / 3, 0.0)

    high_decision = manager.update(
        engine.evaluate(drowsiness=high, distraction=distraction, yawn=yawn), 0.0
    )
    latch.update(high_decision, 0.0)
    normal_assessment = engine.evaluate(drowsiness=normal, distraction=distraction, yawn=yawn)
    clear_decision = manager.update(normal_assessment, 1.0)
    held = latch.update(clear_decision, 1.0)
    cleared = latch.update(manager.update(normal_assessment, 3.0), 3.0)

    assert high_decision.level is AlertLevel.PERSISTENT
    assert normal_assessment.risk_level is RiskLevel.NORMAL
    assert clear_decision.level is AlertLevel.NONE
    assert held.visible is True and held.is_held is True
    assert cleared.visible is False


def test_high_risk_recovery_preserves_historical_perclos_without_active_warning() -> None:
    monitor = DrowsinessMonitor(minimum_observed_seconds=1.0)
    engine = RiskEngine()
    manager = AlertManager()
    latch = VisualAlertLatch(hold_seconds=2.0)
    distraction = DistractionObservation(
        AttentionState.FORWARD, 0.0, 0.0, HeadPose(0.0, 0.0, 0.0)
    )
    yawn = YawnStatus(MouthState.CLOSED, 0.0, 0, None, False)

    monitor.update(_status(EyeState.OPEN), 0.0)
    monitor.update(_status(EyeState.CLOSED), 0.1)
    high = monitor.update(_status(EyeState.CLOSED, 1.9, prolonged=True), 2.0)
    high_risk = engine.evaluate(drowsiness=high, distraction=distraction, yawn=yawn)
    high_alert = manager.update(high_risk, 2.0)
    latch.update(high_alert, 2.0)

    reopening = monitor.update(_status(EyeState.OPEN), 2.1)
    still_confirming = monitor.update(_status(EyeState.OPEN), 3.099)
    recovered = monitor.update(_status(EyeState.OPEN), 3.1)
    recovered_risk = engine.evaluate(drowsiness=recovered, distraction=distraction, yawn=yawn)
    recovered_alert = manager.update(recovered_risk, 3.1)
    retained = latch.update(recovered_alert, 3.1)
    historical_expired = monitor.update(_status(EyeState.OPEN), 5.101)
    normal_risk = engine.evaluate(
        drowsiness=historical_expired,
        distraction=distraction,
        yawn=yawn,
    )
    cleared = latch.update(manager.update(normal_risk, 5.101), 5.101)

    assert high.state is DrowsinessState.HIGH
    assert high_alert.level is AlertLevel.PERSISTENT
    assert reopening.recovery_phase is DrowsinessRecoveryPhase.CONFIRMING_OPEN
    assert still_confirming.state is DrowsinessState.HIGH
    assert recovered.perclos is not None and recovered.perclos > 0.25
    assert recovered.state is DrowsinessState.ELEVATED
    assert recovered.recovery_phase is DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY
    assert recovered_risk.risk_level is RiskLevel.DROWSY
    assert recovered_risk.reasons == ("historical_perclos_evidence",)
    assert recovered_risk.active_warning_required is False
    assert recovered_alert.level is AlertLevel.NONE
    assert recovered_alert.cancel_active_output is True
    assert retained.visible is True and retained.is_held is True
    assert normal_risk.risk_level is RiskLevel.NORMAL
    assert historical_expired.perclos is not None and historical_expired.perclos > 0.25
    assert cleared.visible is False


def test_perclos_only_evidence_cannot_become_acute_high_risk() -> None:
    monitor = DrowsinessMonitor(minimum_observed_seconds=1.0)
    engine = RiskEngine()
    manager = AlertManager()
    distraction = DistractionObservation(
        AttentionState.FORWARD, 0.0, 0.0, HeadPose(0.0, 0.0, 0.0)
    )
    yawn = YawnStatus(MouthState.CLOSED, 0.0, 18, None, False)

    monitor.update(_status(EyeState.OPEN), 0.0)
    monitor.update(_status(EyeState.CLOSED), 0.1)
    result = monitor.update(_status(EyeState.OPEN), 1.1)
    assessment = engine.evaluate(drowsiness=result, distraction=distraction, yawn=yawn)
    alert = manager.update(assessment, 1.1)

    assert result.perclos == pytest.approx(1.0 / 1.1)
    assert result.score == pytest.approx(70.0)
    assert result.state is DrowsinessState.ELEVATED
    assert result.recovery_phase is DrowsinessRecoveryPhase.PERCLOS_ONLY
    assert assessment.risk_level is RiskLevel.NORMAL
    assert assessment.active_warning_required is False
    assert alert.level is AlertLevel.NONE


def _status(
    state: EyeState,
    closure_seconds: float = 0.0,
    *,
    prolonged: bool = False,
):
    from dms.features.eye_analysis import EyeClosureStatus

    return EyeClosureStatus(state, closure_seconds, 0, None, prolonged)
