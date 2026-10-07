"""Tests for retained visual-alert presentation after risk recovery."""

from dms.alerts.manager import AlertDecision, AlertLevel
from dms.alerts.presentation import VisualAlertLatch


def _decision(level: AlertLevel, message: str = "") -> AlertDecision:
    return AlertDecision(level, message, level is not AlertLevel.NONE, False)


def test_visual_alert_remains_for_four_seconds_after_risk_clears() -> None:
    latch = VisualAlertLatch(hold_seconds=4.0)

    active = latch.update(_decision(AlertLevel.VISUAL, "Look forward"), 10.0)
    held = latch.update(_decision(AlertLevel.NONE), 11.0)
    almost_expired = latch.update(_decision(AlertLevel.NONE), 14.9)
    expired = latch.update(_decision(AlertLevel.NONE), 15.0)

    assert active.visible is True and active.is_held is False
    assert held.message == "Look forward" and held.is_held is True
    assert almost_expired.visible is True
    assert expired.visible is False and expired.level is AlertLevel.NONE


def test_new_alert_replaces_a_held_alert() -> None:
    latch = VisualAlertLatch(hold_seconds=4.0)
    latch.update(_decision(AlertLevel.VISUAL, "First"), 1.0)
    latch.update(_decision(AlertLevel.NONE), 2.0)

    replacement = latch.update(_decision(AlertLevel.PERSISTENT, "Second"), 3.0)

    assert replacement.message == "Second"
    assert replacement.level is AlertLevel.PERSISTENT
    assert replacement.is_held is False
