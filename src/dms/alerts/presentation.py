"""Presentation timing for visual alerts, separate from risk decisions."""

from __future__ import annotations

from dataclasses import dataclass

from dms.alerts.manager import AlertDecision, AlertLevel


@dataclass(frozen=True)
class AlertDisplayState:
    """Visual alert state, including whether it is retained after recovery."""

    level: AlertLevel
    message: str
    visible: bool
    is_held: bool


class VisualAlertLatch:
    """Keep the latest visual alert visible briefly after its risk clears."""

    def __init__(self, *, hold_seconds: float = 2.0) -> None:
        if hold_seconds <= 0:
            raise ValueError("hold_seconds must be positive.")
        self._hold_seconds = hold_seconds
        self._last_alert: AlertDecision | None = None
        self._cleared_at: float | None = None
        self._last_timestamp: float | None = None

    def update(self, decision: AlertDecision, timestamp_seconds: float) -> AlertDisplayState:
        """Return an active or recently-cleared visual alert for display only."""
        if self._last_timestamp is not None and timestamp_seconds < self._last_timestamp:
            raise ValueError("Timestamps must be monotonic.")
        self._last_timestamp = timestamp_seconds

        if decision.show_visual:
            self._last_alert = decision
            self._cleared_at = None
            return AlertDisplayState(decision.level, decision.message, True, False)

        if self._last_alert is None:
            return AlertDisplayState(AlertLevel.NONE, "", False, False)
        if self._cleared_at is None:
            self._cleared_at = timestamp_seconds
        if timestamp_seconds - self._cleared_at < self._hold_seconds:
            return AlertDisplayState(
                self._last_alert.level,
                self._last_alert.message,
                True,
                True,
            )

        self._last_alert = None
        self._cleared_at = None
        return AlertDisplayState(AlertLevel.NONE, "", False, False)
