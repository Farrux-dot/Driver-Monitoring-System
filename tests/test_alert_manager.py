"""Unit tests for alert escalation and audio cooldown behavior."""

import pytest

from dms.alerts.manager import AlertLevel, AlertManager
from dms.monitoring.risk_engine import RiskAssessment, RiskLevel


def _assessment(level: RiskLevel) -> RiskAssessment:
    return RiskAssessment(level, ("test_reason",))


def test_normal_and_limited_states_clear_alerts() -> None:
    manager = AlertManager()

    assert manager.update(_assessment(RiskLevel.NORMAL), 0.0).level is AlertLevel.NONE
    assert manager.update(_assessment(RiskLevel.MONITORING_LIMITED), 1.0).level is AlertLevel.NONE


def test_persistent_risk_escalates_once_then_respects_audio_cooldown() -> None:
    manager = AlertManager(audio_escalation_delay_seconds=3.0, audio_cooldown_seconds=10.0)

    visual = manager.update(_assessment(RiskLevel.DROWSY), 0.0)
    assert visual.level is AlertLevel.VISUAL
    assert visual.emit_audio is False
    audio = manager.update(_assessment(RiskLevel.DROWSY), 3.0)
    assert audio.level is AlertLevel.AUDIO
    assert audio.emit_audio is True
    suppressed = manager.update(_assessment(RiskLevel.DROWSY), 4.0)
    assert suppressed.emit_audio is False
    repeated = manager.update(_assessment(RiskLevel.DROWSY), 13.0)
    assert repeated.emit_audio is True


def test_high_risk_escalates_immediately_even_inside_cooldown() -> None:
    manager = AlertManager(audio_escalation_delay_seconds=3.0, audio_cooldown_seconds=10.0)
    manager.update(_assessment(RiskLevel.DISTRACTED), 0.0)
    manager.update(_assessment(RiskLevel.DISTRACTED), 3.0)

    escalated = manager.update(_assessment(RiskLevel.HIGH_RISK), 4.0)

    assert escalated.level is AlertLevel.PERSISTENT
    assert escalated.emit_audio is True


def test_level_three_uses_its_own_four_second_audio_cooldown() -> None:
    manager = AlertManager(audio_cooldown_seconds=10.0, level_3_audio_cooldown_seconds=4.0)

    assert manager.update(_assessment(RiskLevel.HIGH_RISK), 0.0).emit_audio is True
    assert manager.update(_assessment(RiskLevel.HIGH_RISK), 3.9).emit_audio is False
    assert manager.update(_assessment(RiskLevel.HIGH_RISK), 4.0).emit_audio is True


def test_manager_rejects_time_reversal() -> None:
    manager = AlertManager()
    manager.update(_assessment(RiskLevel.DROWSY), 2.0)

    with pytest.raises(ValueError, match="monotonic"):
        manager.update(_assessment(RiskLevel.DROWSY), 1.0)
