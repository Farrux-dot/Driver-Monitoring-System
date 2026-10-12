"""Unit tests for EAR calculation and temporal closure tracking."""

import pytest

from dms.detection.face_landmarks import DetectedFace, Landmark
from dms.features.eye_analysis import (
    EyeClosureTracker,
    EyeState,
    calculate_ear,
    measure_eyes,
)


def test_calculate_ear_for_known_eye_geometry() -> None:
    landmarks = (
        Landmark(0.0, 0.0, 0.0), Landmark(0.0, 1.0, 0.0), Landmark(2.0, 1.0, 0.0),
        Landmark(4.0, 0.0, 0.0), Landmark(2.0, -1.0, 0.0), Landmark(0.0, -1.0, 0.0),
    )

    assert calculate_ear(
        landmarks,
        (0, 1, 2, 3, 4, 5),
        image_width=100,
        image_height=100,
    ) == pytest.approx(0.5)


def test_calculate_ear_rejects_overlapping_eye_corners() -> None:
    landmarks = tuple(Landmark(0.0, 0.0, 0.0) for _ in range(6))

    with pytest.raises(ValueError, match="undefined"):
        calculate_ear(
            landmarks,
            (0, 1, 2, 3, 4, 5),
            image_width=100,
            image_height=100,
        )


def test_measure_eyes_uses_left_and_right_landmark_indices() -> None:
    landmarks = [Landmark(0.0, 0.0, 0.0) for _ in range(388)]
    for indices in ((33, 160, 158, 133, 153, 144), (362, 385, 387, 263, 373, 380)):
        outer, upper_left, upper_right, inner, lower_right, lower_left = indices
        landmarks[outer] = Landmark(0.0, 0.0, 0.0)
        landmarks[upper_left] = Landmark(0.0, 1.0, 0.0)
        landmarks[upper_right] = Landmark(2.0, 1.0, 0.0)
        landmarks[inner] = Landmark(4.0, 0.0, 0.0)
        landmarks[lower_right] = Landmark(2.0, -1.0, 0.0)
        landmarks[lower_left] = Landmark(0.0, -1.0, 0.0)

    metrics = measure_eyes(DetectedFace(tuple(landmarks)), (100, 100, 3))

    assert metrics.left_ear == pytest.approx(0.5)
    assert metrics.right_ear == pytest.approx(0.5)
    assert metrics.average_ear == pytest.approx(0.5)
    assert metrics.bilateral_closure_ear == pytest.approx(0.5)


def test_bilateral_closure_evidence_requires_both_eyes_below_threshold() -> None:
    from dms.features.eye_analysis import EyeMetrics

    asymmetric_noise = EyeMetrics(left_ear=0.15, right_ear=0.26)
    both_closed = EyeMetrics(left_ear=0.15, right_ear=0.17)

    assert asymmetric_noise.bilateral_closure_ear == pytest.approx(0.26)
    assert both_closed.bilateral_closure_ear == pytest.approx(0.17)


def test_tracker_counts_normal_blink_but_not_prolonged_closure_as_blink() -> None:
    tracker = EyeClosureTracker(closed_ear_threshold=0.2, minimum_blink_duration_seconds=0.05,
                                prolonged_eye_closure_seconds=0.8)

    assert tracker.update(0.3, 0.0).eye_state is EyeState.OPEN
    assert tracker.update(0.1, 1.0).eye_state is EyeState.CLOSED
    assert tracker.update(0.1, 1.2).eye_closure_duration_seconds == pytest.approx(0.2)
    normal_blink = tracker.update(0.3, 1.25)
    assert normal_blink.blink_count == 1
    assert normal_blink.last_blink_duration_seconds == pytest.approx(0.25)

    tracker.update(0.1, 2.0)
    extended = tracker.update(0.1, 2.9)
    assert extended.prolonged_eye_closure is True
    reopened = tracker.update(0.3, 3.0)
    assert reopened.blink_count == 1


def test_tracker_marks_missing_landmarks_unknown_and_rejects_time_reversal() -> None:
    tracker = EyeClosureTracker()

    assert tracker.update(None, 1.0).eye_state is EyeState.UNKNOWN
    with pytest.raises(ValueError, match="monotonic"):
        tracker.update(0.3, 0.9)
