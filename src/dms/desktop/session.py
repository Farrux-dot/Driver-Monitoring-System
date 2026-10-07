"""Session lifecycle and structured-log ownership for the desktop app."""

from __future__ import annotations

from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path
import re

from dms.utils.event_logging import JsonlEventLogger, MonitoringEvent


@dataclass(frozen=True)
class SessionInfo:
    """Non-sensitive identifiers and destination for one monitoring session."""

    subject_id: str
    session_id: str
    started_at: datetime
    log_path: Path


class SessionManager:
    """Start and safely finalize one desktop monitoring session at a time."""

    def __init__(self, log_directory: Path) -> None:
        self._log_directory = log_directory
        self._logger: JsonlEventLogger | None = None
        self._current_session: SessionInfo | None = None

    @property
    def current_session(self) -> SessionInfo | None:
        """Return the active session, if any."""
        return self._current_session

    @staticmethod
    def generate_session_id(subject_id: str, *, now: datetime | None = None) -> str:
        """Create a readable, file-safe session identifier."""
        timestamp = now or datetime.now(UTC)
        return f"{_safe_identifier(subject_id, 'subject')}_{timestamp:%Y%m%dT%H%M%SZ}"

    def start(self, *, subject_id: str, session_id: str | None = None,
              started_at: datetime | None = None) -> SessionInfo:
        """Create a JSONL log and register its session metadata."""
        if self._current_session is not None:
            raise RuntimeError("A monitoring session is already active.")
        clean_subject_id = _safe_identifier(subject_id, "subject")
        start_time = started_at or datetime.now(UTC)
        clean_session_id = _safe_identifier(
            session_id or self.generate_session_id(clean_subject_id, now=start_time), "session"
        )
        log_path = self._available_log_path(clean_session_id)
        info = SessionInfo(clean_subject_id, clean_session_id, start_time, log_path)
        self._logger = JsonlEventLogger.open(
            log_path,
            context={
                "subject_id": info.subject_id,
                "session_id": info.session_id,
                "session_started_at": info.started_at.isoformat(),
            },
        )
        self._current_session = info
        return info

    def log(self, event: MonitoringEvent) -> None:
        """Write an event only while an active session owns the log."""
        if self._logger is None:
            raise RuntimeError("Cannot log without an active monitoring session.")
        self._logger.log(event)

    def stop(self) -> SessionInfo | None:
        """Flush and close the active log, returning the completed session."""
        completed = self._current_session
        if self._logger is not None:
            self._logger.close()
        self._logger = None
        self._current_session = None
        return completed

    def _available_log_path(self, session_id: str) -> Path:
        """Avoid appending a new session to a prior session's log."""
        candidate = self._log_directory / f"{session_id}.jsonl"
        suffix = 2
        while candidate.exists():
            candidate = self._log_directory / f"{session_id}_{suffix}.jsonl"
            suffix += 1
        return candidate


def _safe_identifier(value: str, field_name: str) -> str:
    """Normalize user-entered IDs for metadata and Windows-safe file names."""
    normalized = re.sub(r"[^A-Za-z0-9_-]+", "_", value.strip()).strip("_")
    if not normalized:
        raise ValueError(f"{field_name}_id must contain letters, numbers, '_' or '-'.")
    return normalized
