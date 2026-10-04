"""Unit tests for hardware-independent facial-landmark logic."""

from pathlib import Path

import numpy as np
import pytest

from dms.detection.face_landmarks import (
    DetectedFace,
    Landmark,
    LandmarkDetectionError,
    MediaPipeFaceLandmarkerDetector,
    draw_landmarks,
)


def test_pixel_points_scale_and_clip_normalized_landmarks() -> None:
    face = DetectedFace((Landmark(0.0, 0.0, 0.0), Landmark(1.2, -0.5, 0.0), Landmark(0.5, 0.5, 0.0)))

    assert face.pixel_points((10, 20, 3)) == ((0, 0), (19, 0), (10, 4))


def test_pixel_points_rejects_invalid_frame_shape() -> None:
    face = DetectedFace(())

    with pytest.raises(ValueError, match="height and width"):
        face.pixel_points((10,))


def test_draw_landmarks_changes_frame() -> None:
    frame = np.zeros((10, 10, 3), dtype=np.uint8)
    face = DetectedFace((Landmark(0.5, 0.5, 0.0),))

    output = draw_landmarks(frame, face, radius=1)

    assert output is frame
    assert np.any(frame != 0)


def test_draw_landmarks_rejects_zero_radius() -> None:
    with pytest.raises(ValueError, match="at least 1"):
        draw_landmarks(np.zeros((10, 10, 3), dtype=np.uint8), DetectedFace(()), radius=0)


def test_detector_requires_local_model() -> None:
    with pytest.raises(LandmarkDetectionError, match="Face Landmarker model is missing"):
        MediaPipeFaceLandmarkerDetector(model_path=Path("models/not-a-real-face-model.task"))
