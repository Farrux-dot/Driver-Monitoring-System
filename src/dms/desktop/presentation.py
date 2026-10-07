"""Human-readable presentation models for Desktop App V2.

This module translates existing risk and alert outputs into UI copy and visual
tones.  It deliberately does not calculate driver state.
"""

from __future__ import annotations

from dataclasses import dataclass

from dms.alerts.manager import AlertLevel
from dms.alerts.presentation import AlertDisplayState
from dms.monitoring.risk_engine import RiskLevel


@dataclass(frozen=True)
class StatePresentation:
    """Text and visual tone for one already-calculated risk state."""

    title: str
    summary: str
    symbol: str
    tone: str


@dataclass(frozen=True)
class AlertPresentation:
    """Stable-height alert-card content derived from pipeline output."""

    badge: str
    title: str
    reason: str
    tone: str
    active: bool


_STATE_PRESENTATIONS = {
    RiskLevel.NORMAL: StatePresentation(
        "NORMAL", "Driver attention is stable", "OK", "normal"
    ),
    RiskLevel.MONITORING_LIMITED: StatePresentation(
        "ELEVATED", "Monitoring signal is temporarily limited", "!", "elevated"
    ),
    RiskLevel.FACE_NOT_DETECTED: StatePresentation(
        "ELEVATED", "Driver face is not currently visible", "!", "elevated"
    ),
    RiskLevel.DISTRACTED: StatePresentation(
        "DISTRACTED", "Sustained attention away from the road", "!", "warning"
    ),
    RiskLevel.DROWSY: StatePresentation(
        "DROWSY", "Sustained drowsiness indicators detected", "ZZ", "warning"
    ),
    RiskLevel.HIGH_RISK: StatePresentation(
        "HIGH RISK", "Immediate driver attention is required", "!!", "critical"
    ),
}

_REASON_COPY = {
    "sustained_face_absence": "Driver face has not been detected for a sustained period.",
    "high_drowsiness": "Strong drowsiness indicators are persisting.",
    "elevated_drowsiness": "A sustained eye-closure pattern was detected.",
    "looking_away": "The driver's head has remained turned away.",
    "continuous_looking_away": "The driver has been looking away continuously.",
    "sustained_mouth_opening": "Sustained mouth opening supports the drowsiness observation.",
    "insufficient_eye_data": "More reliable eye observations are needed.",
    "brief_face_loss": "The face was briefly unavailable to the camera.",
    "pose_unavailable": "Head orientation is temporarily unavailable.",
}


def present_state(risk_level: RiskLevel) -> StatePresentation:
    """Return stable UI text for an existing risk-engine state."""
    return _STATE_PRESENTATIONS[risk_level]


def readable_reason(reason_code: str) -> str:
    """Translate an internal reason code without exposing snake_case to users."""
    return _REASON_COPY.get(reason_code, reason_code.replace("_", " ").capitalize() + ".")


def present_alert(*, risk_level: RiskLevel, reasons: tuple[str, ...], level: AlertLevel,
                  show_visual: bool, retained: AlertDisplayState) -> AlertPresentation:
    """Describe an active, cleared, or idle alert without changing alert timing."""
    if show_visual:
        labels = {
            AlertLevel.VISUAL: "LEVEL 1 · VISUAL",
            AlertLevel.AUDIO: "LEVEL 2 · AUDIO",
            AlertLevel.PERSISTENT: "LEVEL 3 · HIGH RISK",
        }
        titles = {
            RiskLevel.DISTRACTED: "DISTRACTION DETECTED",
            RiskLevel.DROWSY: "DROWSINESS DETECTED",
            RiskLevel.HIGH_RISK: "HIGH-RISK CONDITION",
            RiskLevel.FACE_NOT_DETECTED: "DRIVER NOT VISIBLE",
        }
        reason = readable_reason(reasons[0]) if reasons else "Driver attention is required."
        tone = "critical" if level is AlertLevel.PERSISTENT else "warning"
        return AlertPresentation(
            labels.get(level, "DRIVER ALERT"),
            titles.get(risk_level, "DRIVER ATTENTION REQUIRED"),
            reason,
            tone,
            True,
        )

    if retained.visible and retained.is_held:
        message = retained.message.lower()
        if "drows" in message or "eye-closure" in message:
            title = "DROWSINESS EVENT CLEARED"
        elif "head turned" in message or "attention" in message:
            title = "DISTRACTION EVENT CLEARED"
        elif "face" in message:
            title = "VISIBILITY EVENT CLEARED"
        else:
            title = "DRIVER EVENT CLEARED"
        return AlertPresentation(
            "RECENT EVENT · CLEARED",
            title,
            "Driver state returned to normal. This notice will clear shortly.",
            "cleared",
            False,
        )

    return AlertPresentation(
        "SYSTEM READY",
        "NO ACTIVE ALERT",
        "Monitoring will surface persistent safety observations here.",
        "idle",
        False,
    )


def format_attention(value: str) -> str:
    """Make an existing attention enum value suitable for display."""
    labels = {
        "forward": "Forward",
        "looking_away": "Looking away",
        "brief_glance": "Brief glance",
        "brief_face_loss": "Brief face loss",
        "face_not_detected": "Face missing",
        "pose_unavailable": "Pose unavailable",
    }
    return labels.get(value, value.replace("_", " ").title())
