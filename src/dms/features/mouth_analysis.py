"""Mouth-opening measurements and temporal yawn observations."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from math import hypot

from dms.detection.face_landmarks import DetectedFace, Landmark

UPPER_LIP_CENTER_INDEX = 13
LOWER_LIP_CENTER_INDEX = 14
LEFT_MOUTH_CORNER_INDEX = 61
RIGHT_MOUTH_CORNER_INDEX = 291


class MouthState(str, Enum):
    """Observable mouth state; UNKNOWN indicates unavailable landmarks."""

    CLOSED = "closed"
    OPEN = "open"
    UNKNOWN = "unknown"


@dataclass(frozen=True)
class MouthMetrics:
    """Per-frame normalized mouth-opening measurement."""

    opening_ratio: float


@dataclass(frozen=True)
class YawnStatus:
    """Temporal open-mouth observations; not a fatigue classification."""

    mouth_state: MouthState
    mouth_open_duration_seconds: float
    yawn_count: int
    last_yawn_duration_seconds: float | None
    sustained_yawn_observed: bool


def _pixel_distance(first: Landmark, second: Landmark, *, image_width: int,
                    image_height: int) -> float:
    return hypot((first.x - second.x) * image_width,
                 (first.y - second.y) * image_height)


def calculate_mouth_opening_ratio(landmarks: tuple[Landmark, ...], *, image_width: int,
                                  image_height: int) -> float:
    """Calculate vertical lip separation normalized by mouth-corner distance."""
    if image_width <= 0 or image_height <= 0:
        raise ValueError("Image dimensions must be positive.")
    try:
        upper_lip = landmarks[UPPER_LIP_CENTER_INDEX]
        lower_lip = landmarks[LOWER_LIP_CENTER_INDEX]
        left_corner = landmarks[LEFT_MOUTH_CORNER_INDEX]
        right_corner = landmarks[RIGHT_MOUTH_CORNER_INDEX]
    except IndexError as error:
        raise ValueError("Face landmarks do not include the required mouth contour indices.") from error
    mouth_width = _pixel_distance(
        left_corner, right_corner, image_width=image_width, image_height=image_height
    )
    if mouth_width == 0.0:
        raise ValueError("Mouth corners overlap; mouth-opening ratio is undefined.")
    return _pixel_distance(
        upper_lip, lower_lip, image_width=image_width, image_height=image_height
    ) / mouth_width


def measure_mouth(face: DetectedFace, frame_shape: tuple[int, ...]) -> MouthMetrics:
    """Calculate one normalized mouth-opening measurement for a face."""
    if len(frame_shape) < 2:
        raise ValueError("frame_shape must contain height and width.")
    image_height, image_width = frame_shape[:2]
    return MouthMetrics(
        opening_ratio=calculate_mouth_opening_ratio(
            face.landmarks, image_width=image_width, image_height=image_height
        )
    )


class YawnTracker:
    """Track sustained mouth opening to separate it from brief movement."""

    def __init__(self, *, opening_ratio_threshold: float = 0.35,
                 minimum_yawn_duration_seconds: float = 1.50) -> None:
        if opening_ratio_threshold <= 0:
            raise ValueError("opening_ratio_threshold must be positive.")
        if minimum_yawn_duration_seconds <= 0:
            raise ValueError("minimum_yawn_duration_seconds must be positive.")
        self._opening_ratio_threshold = opening_ratio_threshold
        self._minimum_yawn_duration_seconds = minimum_yawn_duration_seconds
        self._open_since: float | None = None
        self._last_timestamp: float | None = None
        self._yawn_count = 0
        self._last_yawn_duration_seconds: float | None = None

    def update(self, opening_ratio: float | None, timestamp_seconds: float) -> YawnStatus:
        """Update temporal state from one mouth measurement or unavailable frame."""
        if self._last_timestamp is not None and timestamp_seconds < self._last_timestamp:
            raise ValueError("Timestamps must be monotonic.")
        self._last_timestamp = timestamp_seconds
        if opening_ratio is None:
            self._open_since = None
            return self._status(MouthState.UNKNOWN, 0.0)
        if opening_ratio < 0:
            raise ValueError("opening_ratio cannot be negative.")
        if opening_ratio >= self._opening_ratio_threshold:
            if self._open_since is None:
                self._open_since = timestamp_seconds
            duration = timestamp_seconds - self._open_since
            return self._status(MouthState.OPEN, duration)
        if self._open_since is not None:
            duration = timestamp_seconds - self._open_since
            if duration >= self._minimum_yawn_duration_seconds:
                self._yawn_count += 1
                self._last_yawn_duration_seconds = duration
            self._open_since = None
        return self._status(MouthState.CLOSED, 0.0)

    def _status(self, mouth_state: MouthState, duration: float) -> YawnStatus:
        return YawnStatus(
            mouth_state=mouth_state,
            mouth_open_duration_seconds=duration,
            yawn_count=self._yawn_count,
            last_yawn_duration_seconds=self._last_yawn_duration_seconds,
            sustained_yawn_observed=(mouth_state is MouthState.OPEN
                                     and duration >= self._minimum_yawn_duration_seconds),
        )
