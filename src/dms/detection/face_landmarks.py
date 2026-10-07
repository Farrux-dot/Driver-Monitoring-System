"""MediaPipe facial-landmark detection for driver-facing video frames."""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Any

import cv2
import numpy as np

from dms.utils.runtime_paths import resource_path


class LandmarkDetectionError(RuntimeError):
    """Raised when facial landmark detection cannot process a frame."""


DEFAULT_MODEL_PATH = resource_path("models/face_landmarker.task")


@dataclass(frozen=True)
class Landmark:
    """One normalized 3D face landmark returned by MediaPipe."""

    x: float
    y: float
    z: float


@dataclass(frozen=True)
class DetectedFace:
    """Facial landmarks for one detected face, in normalized image coordinates."""

    landmarks: tuple[Landmark, ...]

    def pixel_points(self, frame_shape: tuple[int, ...]) -> tuple[tuple[int, int], ...]:
        """Convert normalized landmarks to clipped image pixel coordinates."""
        if len(frame_shape) < 2:
            raise ValueError("frame_shape must contain height and width.")
        height, width = frame_shape[:2]
        if height < 1 or width < 1:
            raise ValueError("frame dimensions must be positive.")
        return tuple(
            (min(max(round(point.x * (width - 1)), 0), width - 1),
             min(max(round(point.y * (height - 1)), 0), height - 1))
            for point in self.landmarks
        )


def _to_detected_faces(detected_landmark_sets: Any) -> tuple[DetectedFace, ...]:
    """Convert current MediaPipe nested landmark lists to project data objects."""
    return tuple(
        DetectedFace(tuple(Landmark(point.x, point.y, point.z) for point in landmark_set))
        for landmark_set in detected_landmark_sets
    )


class MediaPipeFaceLandmarkerDetector:
    """Detect one driver's facial landmarks using MediaPipe Face Landmarker.

    The detector deliberately exposes only landmarks. Eye, mouth, head-pose,
    and attention interpretation belong to later feature modules.
    """

    def __init__(
        self,
        *,
        max_num_faces: int = 1,
        min_detection_confidence: float = 0.5,
        min_tracking_confidence: float = 0.5,
        model_path: Path = DEFAULT_MODEL_PATH,
    ) -> None:
        if max_num_faces < 1:
            raise ValueError("max_num_faces must be at least 1.")
        for name, value in {
            "min_detection_confidence": min_detection_confidence,
            "min_tracking_confidence": min_tracking_confidence,
        }.items():
            if not 0.0 <= value <= 1.0:
                raise ValueError(f"{name} must be between 0.0 and 1.0.")
        try:
            import mediapipe as mp
        except ImportError as error:
            raise LandmarkDetectionError(
                "MediaPipe is not installed. Run: python -m pip install -r requirements.txt"
            ) from error
        if not model_path.is_file():
            raise LandmarkDetectionError(
                f"Face Landmarker model is missing: {model_path}. "
                "Run: python -m dms.detection.download_model"
            )

        options = mp.tasks.vision.FaceLandmarkerOptions(
            base_options=mp.tasks.BaseOptions(model_asset_path=str(model_path)),
            running_mode=mp.tasks.vision.RunningMode.IMAGE,
            num_faces=max_num_faces,
            min_face_detection_confidence=min_detection_confidence,
            min_face_presence_confidence=min_detection_confidence,
            min_tracking_confidence=min_tracking_confidence,
        )
        self._mp: Any = mp
        self._landmarker: Any = mp.tasks.vision.FaceLandmarker.create_from_options(options)

    def detect(self, frame_bgr: np.ndarray) -> tuple[DetectedFace, ...]:
        """Return detected faces from one BGR video frame."""
        if frame_bgr.ndim != 3 or frame_bgr.shape[2] != 3:
            raise LandmarkDetectionError("Expected a BGR image with shape (height, width, 3).")
        frame_rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
        image = self._mp.Image(image_format=self._mp.ImageFormat.SRGB, data=frame_rgb)
        result = self._landmarker.detect(image)
        return _to_detected_faces(result.face_landmarks)

    def close(self) -> None:
        """Release MediaPipe resources."""
        self._landmarker.close()

    def __enter__(self) -> "MediaPipeFaceLandmarkerDetector":
        return self

    def __exit__(self, *_: object) -> None:
        self.close()


def draw_landmarks(frame_bgr: np.ndarray, face: DetectedFace, *, color: tuple[int, int, int] = (0, 255, 0),
                   radius: int = 1) -> np.ndarray:
    """Draw a lightweight landmark overlay onto a BGR frame and return it."""
    if radius < 1:
        raise ValueError("radius must be at least 1.")
    for point in face.pixel_points(frame_bgr.shape):
        cv2.circle(frame_bgr, point, radius, color, thickness=-1, lineType=cv2.LINE_AA)
    return frame_bgr
