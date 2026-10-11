"""Regression diagnostics for the Android persistent-L3 eye-state defect."""

from __future__ import annotations

import pytest

from dms.alerts.manager import AlertLevel, AlertManager
from dms.alerts.presentation import VisualAlertLatch
from dms.features.eye_analysis import EyeClosureTracker, EyeState
from dms.features.head_pose import HeadPose
from dms.features.mouth_analysis import MouthState, YawnStatus
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.drowsiness import DrowsinessObservation, DrowsinessState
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
