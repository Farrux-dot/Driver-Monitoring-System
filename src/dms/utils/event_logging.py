"""Structured, privacy-conscious logging for DMS monitoring observations."""

from __future__ import annotations

from dataclasses import asdict, dataclass
from datetime import UTC, datetime
import json
from pathlib import Path
from typing import Mapping, TextIO

from dms.alerts.manager import AlertDecision
from dms.features.eye_analysis import EyeClosureStatus
from dms.features.mouth_analysis import YawnStatus
from dms.monitoring.distraction import DistractionObservation
from dms.monitoring.drowsiness import DrowsinessObservation
from dms.monitoring.risk_engine import RiskAssessment


@dataclass(frozen=True)
class MonitoringEvent:
    """One serializable monitoring observation without image or identity data."""

    timestamp: str
    event_type: str
    eye_state: str
    eye_closure_duration_seconds: float
    blink_count: int
    perclos: float | None
    mouth_state: str
    yawn_count: int
    head_yaw_degrees: float | None
    head_pitch_degrees: float | None
    head_roll_degrees: float | None
    attention_state: str
    drowsiness_score: float | None
    drowsiness_state: str
    risk_level: str
    risk_reasons: tuple[str, ...]
    alert_level: int
    alert_message: str
    alert_audio_requested: bool

    def to_record(self) -> dict[str, object]:
        """Return a JSON-compatible event record with list-based reasons."""
        record = asdict(self)
        record["risk_reasons"] = list(self.risk_reasons)
        return record


def build_monitoring_event(
    *,
    event_type: str,
    eye_status: EyeClosureStatus,
    yawn_status: YawnStatus,
    distraction: DistractionObservation,
    drowsiness: DrowsinessObservation,
    assessment: RiskAssessment,
    decision: AlertDecision,
    timestamp: datetime | None = None,
) -> MonitoringEvent:
    """Combine component observations into one schema-stable event."""
    pose = distraction.pose
    event_timestamp = timestamp or datetime.now(UTC)
    return MonitoringEvent(
        timestamp=event_timestamp.isoformat(),
        event_type=event_type,
        eye_state=eye_status.eye_state.value,
        eye_closure_duration_seconds=eye_status.eye_closure_duration_seconds,
        blink_count=eye_status.blink_count,
        perclos=drowsiness.perclos,
        mouth_state=yawn_status.mouth_state.value,
        yawn_count=yawn_status.yawn_count,
        head_yaw_degrees=pose.yaw_degrees if pose else None,
        head_pitch_degrees=pose.pitch_degrees if pose else None,
        head_roll_degrees=pose.roll_degrees if pose else None,
        attention_state=distraction.attention_state.value,
        drowsiness_score=drowsiness.score,
        drowsiness_state=drowsiness.state.value,
        risk_level=assessment.risk_level.value,
        risk_reasons=assessment.reasons,
        alert_level=int(decision.level),
        alert_message=decision.message,
        alert_audio_requested=decision.emit_audio,
    )


class JsonlEventLogger:
    """Append monitoring events as one UTF-8 JSON object per line."""

    def __init__(self, stream: TextIO, *, close_stream: bool = False,
                 context: Mapping[str, str] | None = None) -> None:
        self._stream = stream
        self._close_stream = close_stream
        self._context = dict(context or {})

    @classmethod
    def open(cls, path: Path, *, context: Mapping[str, str] | None = None) -> JsonlEventLogger:
        """Create parent directories and open an append-only JSONL log file."""
        path.parent.mkdir(parents=True, exist_ok=True)
        return cls(path.open("a", encoding="utf-8"), close_stream=True, context=context)

    def log(self, event: MonitoringEvent) -> None:
        """Write and flush one event so interrupted sessions retain prior data."""
        self._stream.write(json.dumps({**self._context, **event.to_record()}, sort_keys=True) + "\n")
        self._stream.flush()

    def close(self) -> None:
        """Close a path-backed stream; leave caller-owned streams available."""
        if self._close_stream and not self._stream.closed:
            self._stream.close()

    def __enter__(self) -> JsonlEventLogger:
        return self

    def __exit__(self, *_: object) -> None:
        self.close()
