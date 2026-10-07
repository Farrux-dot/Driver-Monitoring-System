"""Tests for desktop session metadata and safe JSONL finalization."""

from datetime import UTC, datetime
import json
from pathlib import Path

import pytest

from dms.desktop.session import SessionManager
from dms.utils.event_logging import MonitoringEvent


def _event() -> MonitoringEvent:
    return MonitoringEvent(
        timestamp="2026-10-07T12:00:00+00:00", event_type="frame", eye_state="open",
        eye_closure_duration_seconds=0.0, blink_count=0, perclos=None, mouth_state="closed",
        yawn_count=0, head_yaw_degrees=0.0, head_pitch_degrees=0.0, head_roll_degrees=0.0,
        attention_state="forward", drowsiness_score=None, drowsiness_state="insufficient_data",
        risk_level="monitoring_limited", risk_reasons=("insufficient_eye_data",),
        alert_level=0, alert_message="", alert_audio_requested=False,
    )


def test_session_manager_writes_context_and_closes_log(tmp_path: Path) -> None:
    manager = SessionManager(tmp_path)
    started = datetime(2026, 10, 7, 12, 0, tzinfo=UTC)

    session = manager.start(subject_id="Driver One", session_id="morning run", started_at=started)
    manager.log(_event())
    completed = manager.stop()

    assert completed == session
    assert manager.current_session is None
    record = json.loads(session.log_path.read_text(encoding="utf-8"))
    assert record["subject_id"] == "Driver_One"
    assert record["session_id"] == "morning_run"
    assert record["session_started_at"] == "2026-10-07T12:00:00+00:00"
    assert record["risk_level"] == "monitoring_limited"


def test_session_manager_requires_an_active_session_for_events(tmp_path: Path) -> None:
    manager = SessionManager(tmp_path)

    with pytest.raises(RuntimeError, match="active monitoring session"):
        manager.log(_event())


def test_session_manager_supports_repeated_sessions_without_overwriting(tmp_path: Path) -> None:
    manager = SessionManager(tmp_path)
    started = datetime(2026, 10, 7, 12, 0, tzinfo=UTC)

    first = manager.start(subject_id="Driver_01", session_id="review", started_at=started)
    manager.stop()
    second = manager.start(subject_id="Driver_01", session_id="review", started_at=started)
    manager.stop()

    assert first.log_path.name == "review.jsonl"
    assert second.log_path.name == "review_2.jsonl"
    assert first.log_path.exists()
    assert second.log_path.exists()
