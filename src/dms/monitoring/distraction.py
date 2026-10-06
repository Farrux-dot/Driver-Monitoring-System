"""Temporal observations of head orientation and face availability."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum

from dms.features.head_pose import HeadPose, is_approximately_forward


class AttentionState(str, Enum):
    """Observable attention proxies, not verified driver attention states."""

    FORWARD = "forward"
    BRIEF_GLANCE = "brief_glance"
    LOOKING_AWAY = "looking_away"
    BRIEF_FACE_LOSS = "brief_face_loss"
    FACE_NOT_DETECTED = "face_not_detected"
    POSE_UNAVAILABLE = "pose_unavailable"


@dataclass(frozen=True)
class DistractionObservation:
    """Duration-qualified head-orientation and face-presence observations."""

    attention_state: AttentionState
    looking_away_duration_seconds: float
    face_absent_duration_seconds: float
    pose: HeadPose | None


class DistractionTracker:
    """Require persistence before reporting head-turn or face-absence events."""

    def __init__(
        self,
        *,
        brief_glance_grace_seconds: float = 2.0,
        face_absence_threshold_seconds: float = 2.0,
        maximum_yaw_degrees: float = 25.0,
        maximum_pitch_degrees: float = 20.0,
        maximum_roll_degrees: float = 25.0,
    ) -> None:
        if brief_glance_grace_seconds <= 0 or face_absence_threshold_seconds <= 0:
            raise ValueError("Temporal thresholds must be positive.")
        if min(maximum_yaw_degrees, maximum_pitch_degrees, maximum_roll_degrees) <= 0:
            raise ValueError("Forward-orientation limits must be positive.")
        self._brief_glance_grace_seconds = brief_glance_grace_seconds
        self._face_absence_threshold_seconds = face_absence_threshold_seconds
        self._forward_limits = (maximum_yaw_degrees, maximum_pitch_degrees, maximum_roll_degrees)
        self._away_since: float | None = None
        self._face_absent_since: float | None = None
        self._last_timestamp: float | None = None

    def update(self, *, face_detected: bool, pose: HeadPose | None,
               timestamp_seconds: float) -> DistractionObservation:
        """Update state from one frame's face availability and head pose."""
        if self._last_timestamp is not None and timestamp_seconds < self._last_timestamp:
            raise ValueError("Timestamps must be monotonic.")
        self._last_timestamp = timestamp_seconds

        if not face_detected:
            self._away_since = None
            if self._face_absent_since is None:
                self._face_absent_since = timestamp_seconds
            duration = timestamp_seconds - self._face_absent_since
            state = (AttentionState.FACE_NOT_DETECTED if duration >= self._face_absence_threshold_seconds
                     else AttentionState.BRIEF_FACE_LOSS)
            return DistractionObservation(state, 0.0, duration, None)

        self._face_absent_since = None
        if pose is None:
            self._away_since = None
            return DistractionObservation(AttentionState.POSE_UNAVAILABLE, 0.0, 0.0, None)

        facing_forward = is_approximately_forward(
            pose,
            maximum_yaw_degrees=self._forward_limits[0],
            maximum_pitch_degrees=self._forward_limits[1],
            maximum_roll_degrees=self._forward_limits[2],
        )
        if facing_forward:
            self._away_since = None
            return DistractionObservation(AttentionState.FORWARD, 0.0, 0.0, pose)

        if self._away_since is None:
            self._away_since = timestamp_seconds
        duration = timestamp_seconds - self._away_since
        state = (AttentionState.LOOKING_AWAY if duration >= self._brief_glance_grace_seconds
                 else AttentionState.BRIEF_GLANCE)
        return DistractionObservation(state, duration, 0.0, pose)
