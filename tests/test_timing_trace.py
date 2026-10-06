"""Tests for opt-in monitoring-to-alert timing instrumentation."""

from dms.alerts.manager import AlertDecision, AlertLevel
from dms.features.eye_analysis import EyeClosureStatus, EyeState
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.risk_engine import RiskAssessment, RiskLevel
from dms.utils.timing_trace import PipelineTimingTracer


def _eye(state: EyeState) -> EyeClosureStatus:
    return EyeClosureStatus(state, 0.0, 0, None, False)


def _distraction(state: AttentionState) -> DistractionObservation:
    return DistractionObservation(state, 0.0, 0.0, None)


def test_trace_marks_head_turn_raw_timer_risk_and_alert_transitions() -> None:
    tracer = PipelineTimingTracer()
    visual = AlertDecision(AlertLevel.VISUAL, "", True, False)
    audio = AlertDecision(AlertLevel.AUDIO, "", True, True)

    started = tracer.observe(timestamp_seconds=10.0, eye_status=_eye(EyeState.OPEN),
                             distraction=_distraction(AttentionState.BRIEF_GLANCE),
                             assessment=RiskAssessment(RiskLevel.NORMAL, ()),
                             decision=AlertDecision(AlertLevel.NONE, "", False, False))
    transitioned = tracer.observe(timestamp_seconds=12.0, eye_status=_eye(EyeState.OPEN),
                                  distraction=_distraction(AttentionState.LOOKING_AWAY),
                                  assessment=RiskAssessment(RiskLevel.DISTRACTED, ()), decision=visual)
    emitted = tracer.observe(timestamp_seconds=15.0, eye_status=_eye(EyeState.OPEN),
                             distraction=_distraction(AttentionState.LOOKING_AWAY),
                             assessment=RiskAssessment(RiskLevel.DISTRACTED, ()), decision=audio)

    assert [event.stage for event in started] == ["raw_detected", "persistence_timer_started"]
    assert [event.stage for event in transitioned] == ["risk_state_transition", "visual_alert_started"]
    assert transitioned[0].elapsed_seconds == 2.0
    assert [event.stage for event in emitted] == ["visual_alert_started", "audio_alert_emitted"]
    assert emitted[1].elapsed_seconds == 5.0
