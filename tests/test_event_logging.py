"""Unit tests for structured monitoring-event logging."""

from datetime import UTC, datetime
from io import StringIO
import json

from dms.alerts.manager import AlertDecision, AlertLevel
from dms.features.eye_analysis import EyeClosureStatus, EyeState
from dms.features.head_pose import HeadPose
from dms.features.mouth_analysis import MouthState, YawnStatus
from dms.monitoring.distraction import AttentionState, DistractionObservation
from dms.monitoring.drowsiness import DrowsinessObservation, DrowsinessState
from dms.monitoring.risk_engine import RiskAssessment, RiskLevel
from dms.utils.event_logging import JsonlEventLogger, build_monitoring_event


def test_monitoring_event_contains_requested_phase_ten_fields() -> None:
    event = build_monitoring_event(
        event_type="state_change",
        eye_status=EyeClosureStatus(EyeState.CLOSED, 0.9, 4, 0.2, True),
        yawn_status=YawnStatus(MouthState.OPEN, 1.6, 2, 1.5, True),
        distraction=DistractionObservation(
            AttentionState.LOOKING_AWAY, 3.0, 0.0, HeadPose(10.0, -2.0, 1.0)
        ),
        drowsiness=DrowsinessObservation(DrowsinessState.ELEVATED, 42.5, 0.31, 20.0, 0.33, 0.9),
        assessment=RiskAssessment(RiskLevel.DROWSY, ("elevated_drowsiness",)),
        decision=AlertDecision(AlertLevel.AUDIO, "Example warning", True, True),
        timestamp=datetime(2026, 10, 6, 12, 0, tzinfo=UTC),
    )

    assert event.to_record() == {
        "timestamp": "2026-10-06T12:00:00+00:00", "event_type": "state_change",
        "eye_state": "closed", "eye_closure_duration_seconds": 0.9, "blink_count": 4,
        "perclos": 0.31, "mouth_state": "open", "yawn_count": 2,
        "head_yaw_degrees": 10.0, "head_pitch_degrees": -2.0, "head_roll_degrees": 1.0,
        "attention_state": "looking_away", "drowsiness_score": 42.5,
        "drowsiness_state": "elevated", "risk_level": "drowsy",
        "risk_reasons": ["elevated_drowsiness"], "alert_level": 2,
        "alert_message": "Example warning", "alert_audio_requested": True,
    }


def test_jsonl_logger_writes_one_valid_json_object_per_line() -> None:
    stream = StringIO()
    logger = JsonlEventLogger(stream)
    event = build_monitoring_event(
        event_type="audio_alert",
        eye_status=EyeClosureStatus(EyeState.UNKNOWN, 0.0, 0, None, False),
        yawn_status=YawnStatus(MouthState.UNKNOWN, 0.0, 0, None, False),
        distraction=DistractionObservation(AttentionState.FACE_NOT_DETECTED, 0.0, 2.0, None),
        drowsiness=DrowsinessObservation(DrowsinessState.INSUFFICIENT_DATA, None, None, 0.0, 0.0, 0.0),
        assessment=RiskAssessment(RiskLevel.FACE_NOT_DETECTED, ("sustained_face_absence",)),
        decision=AlertDecision(AlertLevel.PERSISTENT, "Face unavailable", True, True),
        timestamp=datetime(2026, 10, 6, 12, 0, tzinfo=UTC),
    )

    logger.log(event)

    assert json.loads(stream.getvalue()) == event.to_record()
