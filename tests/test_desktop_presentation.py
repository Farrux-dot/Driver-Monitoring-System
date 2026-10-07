"""Tests for Desktop V2's human-readable presentation mapping."""

import pytest

from dms.alerts.manager import AlertLevel
from dms.alerts.presentation import AlertDisplayState
from dms.desktop.presentation import format_attention, present_alert, present_state, readable_reason
from dms.monitoring.risk_engine import RiskLevel


@pytest.mark.parametrize(
    ("risk_level", "expected_title"),
    (
        (RiskLevel.NORMAL, "NORMAL"),
        (RiskLevel.MONITORING_LIMITED, "ELEVATED"),
        (RiskLevel.FACE_NOT_DETECTED, "ELEVATED"),
        (RiskLevel.DISTRACTED, "DISTRACTED"),
        (RiskLevel.DROWSY, "DROWSY"),
        (RiskLevel.HIGH_RISK, "HIGH RISK"),
    ),
)
def test_every_risk_level_has_accessible_state_text(
    risk_level: RiskLevel, expected_title: str
) -> None:
    presentation = present_state(risk_level)

    assert presentation.title == expected_title
    assert presentation.symbol
    assert presentation.summary


def test_active_alert_uses_level_and_readable_reason() -> None:
    retained = AlertDisplayState(AlertLevel.AUDIO, "raw message", True, False)

    presentation = present_alert(
        risk_level=RiskLevel.DROWSY,
        reasons=("elevated_drowsiness", "sustained_mouth_opening"),
        level=AlertLevel.AUDIO,
        show_visual=True,
        retained=retained,
    )

    assert presentation.badge == "LEVEL 2 · AUDIO"
    assert presentation.title == "DROWSINESS DETECTED"
    assert presentation.reason == "A sustained eye-closure pattern was detected."
    assert "elevated_drowsiness" not in presentation.reason
    assert presentation.active is True


def test_retained_alert_is_clearly_marked_as_cleared() -> None:
    retained = AlertDisplayState(
        AlertLevel.VISUAL,
        "Driver attention observation: head turned away",
        True,
        True,
    )

    presentation = present_alert(
        risk_level=RiskLevel.NORMAL,
        reasons=(),
        level=AlertLevel.NONE,
        show_visual=False,
        retained=retained,
    )

    assert presentation.badge == "RECENT EVENT · CLEARED"
    assert presentation.title == "DISTRACTION EVENT CLEARED"
    assert presentation.active is False


def test_idle_alert_card_has_stable_content() -> None:
    retained = AlertDisplayState(AlertLevel.NONE, "", False, False)

    presentation = present_alert(
        risk_level=RiskLevel.NORMAL,
        reasons=(),
        level=AlertLevel.NONE,
        show_visual=False,
        retained=retained,
    )

    assert presentation.title == "NO ACTIVE ALERT"
    assert presentation.tone == "idle"


def test_unknown_reason_and_attention_values_remain_readable() -> None:
    assert readable_reason("custom_reason_code") == "Custom reason code."
    assert format_attention("custom_attention_state") == "Custom Attention State"
