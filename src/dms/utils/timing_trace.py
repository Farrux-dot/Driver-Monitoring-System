"""Opt-in transition tracing for real-time monitoring pipeline timing."""

from __future__ import annotations

from dataclasses import dataclass

from dms.alerts.manager import AlertDecision, AlertLevel
from dms.features.eye_analysis import EyeClosureStatus, EyeState
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.risk_engine import RiskAssessment, RiskLevel


@dataclass(frozen=True)
class PipelineTimingEvent:
    """One timestamped state transition in the monitoring-to-alert pipeline."""

    timestamp_seconds: float
    stage: str
    condition: str
    elapsed_seconds: float = 0.0


class PipelineTimingTracer:
    """Report raw-condition, persistence, risk, and alert transition timings."""

    def __init__(self) -> None:
        self._active_conditions: dict[str, float] = {}
        self._last_risk_level = RiskLevel.NORMAL
        self._last_alert_level = AlertLevel.NONE

    def observe(
        self,
        *,
        timestamp_seconds: float,
        eye_status: EyeClosureStatus,
        distraction: DistractionObservation,
        assessment: RiskAssessment,
        decision: AlertDecision,
    ) -> tuple[PipelineTimingEvent, ...]:
        """Return events that occurred in this frame, without writing files."""
        events: list[PipelineTimingEvent] = []
        conditions = self._raw_conditions(eye_status, distraction)
        for condition in conditions:
            if condition not in self._active_conditions:
                self._active_conditions[condition] = timestamp_seconds
                events.append(PipelineTimingEvent(timestamp_seconds, "raw_detected", condition))
                if condition in {"head_outside_forward_range", "face_absent"}:
                    events.append(PipelineTimingEvent(timestamp_seconds, "persistence_timer_started", condition))
        for condition in set(self._active_conditions) - conditions:
            self._active_conditions.pop(condition)

        if assessment.risk_level is not self._last_risk_level:
            events.append(PipelineTimingEvent(
                timestamp_seconds,
                "risk_state_transition",
                assessment.risk_level.value,
                self._oldest_active_elapsed(timestamp_seconds),
            ))
            self._last_risk_level = assessment.risk_level
        if decision.level is not self._last_alert_level and decision.show_visual:
            events.append(PipelineTimingEvent(
                timestamp_seconds,
                "visual_alert_started",
                decision.level.name.lower(),
                self._oldest_active_elapsed(timestamp_seconds),
            ))
            self._last_alert_level = decision.level
        elif not decision.show_visual:
            self._last_alert_level = AlertLevel.NONE
        if decision.emit_audio:
            events.append(PipelineTimingEvent(
                timestamp_seconds,
                "audio_alert_emitted",
                decision.level.name.lower(),
                self._oldest_active_elapsed(timestamp_seconds),
            ))
        return tuple(events)

    @staticmethod
    def _raw_conditions(eye_status: EyeClosureStatus,
                        distraction: DistractionObservation) -> set[str]:
        conditions: set[str] = set()
        if eye_status.eye_state is EyeState.CLOSED:
            conditions.add("eye_closure")
        if distraction.attention_state in (AttentionState.BRIEF_GLANCE, AttentionState.LOOKING_AWAY):
            conditions.add("head_outside_forward_range")
        if distraction.attention_state in (AttentionState.BRIEF_FACE_LOSS, AttentionState.FACE_NOT_DETECTED):
            conditions.add("face_absent")
        return conditions

    def _oldest_active_elapsed(self, timestamp_seconds: float) -> float:
        if not self._active_conditions:
            return 0.0
        return timestamp_seconds - min(self._active_conditions.values())
