"""Escalating, rate-limited alert policy for prototype risk assessments."""

from __future__ import annotations

from dataclasses import dataclass
from enum import IntEnum

from dms.monitoring.risk_engine import RiskAssessment, RiskLevel


class AlertLevel(IntEnum):
    """Escalating prototype alert levels."""

    NONE = 0
    VISUAL = 1
    AUDIO = 2
    PERSISTENT = 3


@dataclass(frozen=True)
class AlertDecision:
    """Alert level and output requests for one timestamped risk assessment."""

    level: AlertLevel
    message: str
    show_visual: bool
    emit_audio: bool
    cancel_active_output: bool = False


class AlertManager:
    """Escalate persistent risks while suppressing repeated audio requests."""

    def __init__(self, *, audio_escalation_delay_seconds: float = 3.0,
                 audio_cooldown_seconds: float = 10.0,
                 level_3_audio_cooldown_seconds: float = 4.0) -> None:
        if min(audio_escalation_delay_seconds, audio_cooldown_seconds,
               level_3_audio_cooldown_seconds) <= 0:
            raise ValueError("Alert timing thresholds must be positive.")
        self._audio_escalation_delay_seconds = audio_escalation_delay_seconds
        self._audio_cooldown_seconds = audio_cooldown_seconds
        self._level_3_audio_cooldown_seconds = level_3_audio_cooldown_seconds
        self._active_risk: RiskLevel | None = None
        self._active_since: float | None = None
        self._last_audio_timestamp: float | None = None
        self._last_timestamp: float | None = None
        self._last_level = AlertLevel.NONE

    def update(self, assessment: RiskAssessment, timestamp_seconds: float) -> AlertDecision:
        """Return the alert decision for a risk assessment at a monotonic timestamp."""
        if self._last_timestamp is not None and timestamp_seconds < self._last_timestamp:
            raise ValueError("Timestamps must be monotonic.")
        self._last_timestamp = timestamp_seconds
        if (
            assessment.risk_level in (RiskLevel.NORMAL, RiskLevel.MONITORING_LIMITED)
            or not assessment.active_warning_required
        ):
            self._active_risk = None
            self._active_since = None
            return self._decision(AlertLevel.NONE, "", False, False)

        changed_risk = assessment.risk_level is not self._active_risk
        if changed_risk:
            self._active_risk = assessment.risk_level
            self._active_since = timestamp_seconds

        level = self._level_for(assessment.risk_level, timestamp_seconds)
        should_request_audio = level >= AlertLevel.AUDIO
        escalation = changed_risk and level >= AlertLevel.AUDIO
        cooldown_seconds = (self._level_3_audio_cooldown_seconds
                            if level is AlertLevel.PERSISTENT else self._audio_cooldown_seconds)
        audio_due = (
            self._last_audio_timestamp is None
            or timestamp_seconds - self._last_audio_timestamp >= cooldown_seconds
        )
        emit_audio = should_request_audio and (escalation or audio_due)
        if emit_audio:
            self._last_audio_timestamp = timestamp_seconds
        return self._decision(level, self._message_for(assessment), True, emit_audio)

    def _decision(self, level: AlertLevel, message: str, show_visual: bool,
                  emit_audio: bool) -> AlertDecision:
        cancel_active_output = self._last_level >= AlertLevel.AUDIO and level < AlertLevel.AUDIO
        self._last_level = level
        return AlertDecision(level, message, show_visual, emit_audio, cancel_active_output)

    def _level_for(self, risk_level: RiskLevel, timestamp_seconds: float) -> AlertLevel:
        if risk_level is RiskLevel.HIGH_RISK:
            return AlertLevel.PERSISTENT
        assert self._active_since is not None
        if timestamp_seconds - self._active_since >= self._audio_escalation_delay_seconds:
            return AlertLevel.AUDIO
        return AlertLevel.VISUAL

    @staticmethod
    def _message_for(assessment: RiskAssessment) -> str:
        messages = {
            RiskLevel.DISTRACTED: "Driver attention observation: head turned away",
            RiskLevel.DROWSY: "Driver drowsiness observation: sustained eye-closure pattern",
            RiskLevel.HIGH_RISK: "High-risk driver-state observation",
            RiskLevel.FACE_NOT_DETECTED: "Driver face not detected",
        }
        return messages.get(assessment.risk_level, "Driver monitoring observation")
