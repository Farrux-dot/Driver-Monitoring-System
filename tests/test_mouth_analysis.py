"""Unit tests for normalized mouth opening and temporal yawn observations."""

import pytest

from dms.detection.face_landmarks import DetectedFace, Landmark
from dms.features.mouth_analysis import (
    MouthState,
    YawnTracker,
    calculate_mouth_opening_ratio,
    measure_mouth,
)


def test_calculate_mouth_opening_ratio_for_known_geometry() -> None:
    landmarks = [Landmark(0.0, 0.0, 0.0) for _ in range(292)]
    landmarks[13] = Landmark(2.0, 1.0, 0.0)
    landmarks[14] = Landmark(2.0, -1.0, 0.0)
    landmarks[61] = Landmark(0.0, 0.0, 0.0)
    landmarks[291] = Landmark(4.0, 0.0, 0.0)

    assert calculate_mouth_opening_ratio(
        tuple(landmarks), image_width=100, image_height=100
    ) == pytest.approx(0.5)
    assert measure_mouth(
        DetectedFace(tuple(landmarks)), (100, 100, 3)
    ).opening_ratio == pytest.approx(0.5)


def test_mouth_opening_ratio_rejects_overlapping_corners() -> None:
    landmarks = [Landmark(0.0, 0.0, 0.0) for _ in range(292)]

    with pytest.raises(ValueError, match="undefined"):
        calculate_mouth_opening_ratio(
            tuple(landmarks), image_width=100, image_height=100
        )


def test_tracker_rejects_brief_opening_and_counts_sustained_opening() -> None:
    tracker = YawnTracker(opening_ratio_threshold=0.35, minimum_yawn_duration_seconds=1.5)
    assert tracker.update(0.2, 0.0).mouth_state is MouthState.CLOSED
    tracker.update(0.5, 1.0)
    brief = tracker.update(0.2, 1.5)
    assert brief.yawn_count == 0

    tracker.update(0.5, 2.0)
    sustained = tracker.update(0.5, 3.6)
    assert sustained.sustained_yawn_observed is True
    completed = tracker.update(0.2, 3.8)
    assert completed.yawn_count == 1
    assert completed.last_yawn_duration_seconds == pytest.approx(1.8)


def test_tracker_handles_unknown_landmarks_and_time_reversal() -> None:
    tracker = YawnTracker()
    assert tracker.update(None, 1.0).mouth_state is MouthState.UNKNOWN

    with pytest.raises(ValueError, match="monotonic"):
        tracker.update(0.1, 0.5)
