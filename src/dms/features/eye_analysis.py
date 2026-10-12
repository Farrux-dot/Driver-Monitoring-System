"""Eye Aspect Ratio measurements and temporal eye-closure observations."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from math import hypot

from dms.detection.face_landmarks import DetectedFace, Landmark

# MediaPipe Face Landmarker contours named by the driver's anatomical side.
# Preview mirroring does not change distances or swap these semantic labels.
LEFT_EYE_INDICES = (362, 385, 387, 263, 373, 380)
RIGHT_EYE_INDICES = (33, 160, 158, 133, 153, 144)


class EyeState(str, Enum):
    """Observable eye state; UNKNOWN means face landmarks are unavailable."""

    OPEN = "open"
    CLOSED = "closed"
    UNKNOWN = "unknown"


@dataclass(frozen=True)
class EyeMetrics:
    """Per-frame eye openness metrics derived from facial landmarks."""

    left_ear: float
    right_ear: float

    @property
    def average_ear(self) -> float:
        """Return the mean EAR over both eyes."""
        return (self.left_ear + self.right_ear) / 2.0

    @property
    def bilateral_closure_ear(self) -> float:
        """Return conservative bilateral-closure evidence.

        Both eyes must be below the configured threshold. This prevents one
        asymmetric/noisy contour from closing the pair through averaging.
        """
        return max(self.left_ear, self.right_ear)


@dataclass(frozen=True)
class EyeClosureStatus:
    """Temporal eye-closure observations; not a drowsiness classification."""

    eye_state: EyeState
    eye_closure_duration_seconds: float
    blink_count: int
    last_blink_duration_seconds: float | None
    prolonged_eye_closure: bool


def _pixel_distance(first: Landmark, second: Landmark, *, image_width: int,
                    image_height: int) -> float:
    """Return distance after restoring normalized X/Y pixel aspect."""
    return hypot((first.x - second.x) * image_width,
                 (first.y - second.y) * image_height)


def calculate_ear(landmarks: tuple[Landmark, ...], eye_indices: tuple[int, int, int, int, int, int],
                  *, image_width: int, image_height: int) -> float:
    """Calculate EAR from six ordered eye-contour landmarks.

    The ordered points represent the outer corner, upper-left, upper-right,
    inner corner, lower-right, and lower-left positions on the eye contour.
    """
    if image_width <= 0 or image_height <= 0:
        raise ValueError("Image dimensions must be positive.")
    try:
        outer, upper_left, upper_right, inner, lower_right, lower_left = (
            landmarks[index] for index in eye_indices
        )
    except IndexError as error:
        raise ValueError("Face landmarks do not include the required eye contour indices.") from error
    horizontal_distance = _pixel_distance(
        outer, inner, image_width=image_width, image_height=image_height
    )
    if horizontal_distance == 0.0:
        raise ValueError("Eye corners overlap; EAR is undefined.")
    return (
        _pixel_distance(upper_left, lower_left, image_width=image_width,
                        image_height=image_height)
        + _pixel_distance(upper_right, lower_right, image_width=image_width,
                          image_height=image_height)
    ) / (2.0 * horizontal_distance)


def measure_eyes(face: DetectedFace, frame_shape: tuple[int, ...]) -> EyeMetrics:
    """Calculate left, right, and average eye openness for one detected face."""
    if len(frame_shape) < 2:
        raise ValueError("frame_shape must contain height and width.")
    image_height, image_width = frame_shape[:2]
    return EyeMetrics(
        left_ear=calculate_ear(
            face.landmarks, LEFT_EYE_INDICES,
            image_width=image_width, image_height=image_height,
        ),
        right_ear=calculate_ear(
            face.landmarks, RIGHT_EYE_INDICES,
            image_width=image_width, image_height=image_height,
        ),
    )


class EyeClosureTracker:
    """Track blink and sustained-closure durations across timestamped frames."""

    def __init__(
        self,
        *,
        closed_ear_threshold: float = 0.21,
        minimum_blink_duration_seconds: float = 0.05,
        prolonged_eye_closure_seconds: float = 0.80,
    ) -> None:
        if closed_ear_threshold <= 0:
            raise ValueError("closed_ear_threshold must be positive.")
        if minimum_blink_duration_seconds < 0:
            raise ValueError("minimum_blink_duration_seconds cannot be negative.")
        if prolonged_eye_closure_seconds <= minimum_blink_duration_seconds:
            raise ValueError("prolonged_eye_closure_seconds must exceed the minimum blink duration.")
        self._closed_ear_threshold = closed_ear_threshold
        self._minimum_blink_duration_seconds = minimum_blink_duration_seconds
        self._prolonged_eye_closure_seconds = prolonged_eye_closure_seconds
        self._closed_since: float | None = None
        self._last_timestamp: float | None = None
        self._blink_count = 0
        self._last_blink_duration_seconds: float | None = None

    def update(self, average_ear: float | None, timestamp_seconds: float) -> EyeClosureStatus:
        """Update state from an EAR measurement or unavailable landmark frame."""
        if self._last_timestamp is not None and timestamp_seconds < self._last_timestamp:
            raise ValueError("Timestamps must be monotonic.")
        self._last_timestamp = timestamp_seconds

        if average_ear is None:
            self._closed_since = None
            return self._status(EyeState.UNKNOWN, closure_duration=0.0)

        if average_ear < 0:
            raise ValueError("average_ear cannot be negative.")
        if average_ear < self._closed_ear_threshold:
            if self._closed_since is None:
                self._closed_since = timestamp_seconds
            duration = timestamp_seconds - self._closed_since
            return self._status(EyeState.CLOSED, closure_duration=duration)

        if self._closed_since is not None:
            duration = timestamp_seconds - self._closed_since
            if self._minimum_blink_duration_seconds <= duration < self._prolonged_eye_closure_seconds:
                self._blink_count += 1
                self._last_blink_duration_seconds = duration
            self._closed_since = None
        return self._status(EyeState.OPEN, closure_duration=0.0)

    def _status(self, eye_state: EyeState, *, closure_duration: float) -> EyeClosureStatus:
        return EyeClosureStatus(
            eye_state=eye_state,
            eye_closure_duration_seconds=closure_duration,
            blink_count=self._blink_count,
            last_blink_duration_seconds=self._last_blink_duration_seconds,
            prolonged_eye_closure=(
                eye_state is EyeState.CLOSED
                and closure_duration >= self._prolonged_eye_closure_seconds
            ),
        )
