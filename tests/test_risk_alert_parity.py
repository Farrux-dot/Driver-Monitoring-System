"""Shared Desktop/Android parity fixtures for drowsiness, risk, and alerts."""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from dms.alerts.manager import AlertManager
from dms.alerts.presentation import VisualAlertLatch
from dms.features.eye_analysis import EyeClosureStatus, EyeState
from dms.features.mouth_analysis import MouthState, YawnStatus
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.drowsiness import DrowsinessMonitor, DrowsinessObservation, DrowsinessState
from dms.monitoring.risk_engine import RiskAssessment, RiskEngine, RiskLevel


FIXTURES = Path(__file__).resolve().parents[1] / "shared" / "fixtures"


def _fixture(name: str) -> dict[str, object]:
    return json.loads((FIXTURES / name).read_text(encoding="utf-8"))


def _eye_status(state: EyeState, closure_seconds: float = 0.0) -> EyeClosureStatus:
    return EyeClosureStatus(state, closure_seconds, 0, None, closure_seconds >= 0.8)


def test_drowsiness_scoring_fixture_matches_desktop() -> None:
    for case in _fixture("drowsiness_scoring_v1.json")["cases"]:
        inputs = case["input"]
        expected = case["expected"]
        observed = inputs["observed_s"]
        perclos = inputs["perclos"]
        closure = inputs["closure_s"]
        monitor = DrowsinessMonitor()
        monitor.update(_eye_status(EyeState.OPEN), 0.0)

        if perclos is None:
            actual = monitor.update(_eye_status(EyeState.OPEN), observed)
        elif perclos == 0.0:
            actual = monitor.update(_eye_status(EyeState.OPEN, closure), observed)
        else:
            closed_at = observed * (1.0 - perclos)
            monitor.update(_eye_status(EyeState.CLOSED), closed_at)
            final_state = EyeState.CLOSED if closure > 0.0 else EyeState.OPEN
            actual = monitor.update(_eye_status(final_state, closure), observed)

        assert actual.state.value == expected["state"], case["id"]
        if expected["score"] is None:
            assert actual.score is None, case["id"]
        else:
            assert actual.score == pytest.approx(expected["score"]), case["id"]


def test_risk_precedence_fixture_matches_desktop() -> None:
    engine = RiskEngine()
    for case in _fixture("risk_cases_v1.json")["cases"]:
        inputs = case["input"]
        expected = case["expected"]
        drowsiness = DrowsinessObservation(
            state=DrowsinessState(inputs["drowsiness_state"]),
            score=None,
            perclos=None,
            observed_seconds=20.0,
            coverage=0.5,
            current_closure_seconds=0.0,
        )
        distraction = DistractionObservation(
            attention_state=AttentionState(inputs["attention_state"]),
            looking_away_duration_seconds=inputs["looking_away_duration_s"],
            face_absent_duration_seconds=0.0,
            pose=None,
        )
        yawn = YawnStatus(
            mouth_state=MouthState.OPEN if inputs["sustained_yawn_observed"] else MouthState.CLOSED,
            mouth_open_duration_seconds=2.0 if inputs["sustained_yawn_observed"] else 0.0,
            yawn_count=0,
            last_yawn_duration_seconds=None,
            sustained_yawn_observed=inputs["sustained_yawn_observed"],
        )

        actual = engine.evaluate(drowsiness=drowsiness, distraction=distraction, yawn=yawn)

        assert actual.risk_level.value == expected["risk_state"], case["id"]
        assert list(actual.reasons) == expected["reasons"], case["id"]


def test_alert_timeline_fixture_matches_desktop() -> None:
    manager = AlertManager()
    latch = VisualAlertLatch(hold_seconds=2.0)
    for sample in _fixture("alert_timeline_v1.json")["samples"]:
        assessment = RiskAssessment(
            risk_level=RiskLevel(sample["input"]["risk_state"]),
            reasons=tuple(sample["input"]["reasons"]),
        )
        decision = manager.update(assessment, sample["timestamp_s"])
        display = latch.update(decision, sample["timestamp_s"])
        expected = sample["expected"]

        assert int(decision.level) == expected["alert_level"]
        assert decision.message == expected["message"]
        assert decision.show_visual is expected["show_visual"]
        assert decision.emit_audio is expected["emit_audio"]
        assert decision.cancel_active_output is expected.get("cancel_output", False)
        assert int(display.level) == expected["display_level"]
        assert display.message == expected["display_message"]
        assert display.visible is expected["display_visible"]
        assert display.is_held is expected["display_is_held"]
