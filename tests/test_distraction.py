"""Unit tests for duration-qualified distraction observations."""

import pytest

from dms.features.head_pose import HeadPose
from dms.monitoring.distraction import AttentionState, DistractionTracker


FORWARD_POSE = HeadPose(0.0, 0.0, 0.0)
AWAY_POSE = HeadPose(35.0, 0.0, 0.0)


def test_tracker_allows_brief_glance_before_looking_away() -> None:
    tracker = DistractionTracker(brief_glance_grace_seconds=2.0, face_absence_threshold_seconds=2.0)

    assert tracker.update(face_detected=True, pose=FORWARD_POSE, timestamp_seconds=0.0).attention_state is AttentionState.FORWARD
    brief = tracker.update(face_detected=True, pose=AWAY_POSE, timestamp_seconds=1.0)
    assert brief.attention_state is AttentionState.BRIEF_GLANCE
    away = tracker.update(face_detected=True, pose=AWAY_POSE, timestamp_seconds=3.1)
    assert away.attention_state is AttentionState.LOOKING_AWAY
    assert away.looking_away_duration_seconds == pytest.approx(2.1)
    assert tracker.update(face_detected=True, pose=FORWARD_POSE, timestamp_seconds=3.2).attention_state is AttentionState.FORWARD


def test_tracker_requires_sustained_face_absence() -> None:
    tracker = DistractionTracker(brief_glance_grace_seconds=2.0, face_absence_threshold_seconds=2.0)

    assert tracker.update(face_detected=False, pose=None, timestamp_seconds=0.0).attention_state is AttentionState.BRIEF_FACE_LOSS
    absent = tracker.update(face_detected=False, pose=None, timestamp_seconds=2.1)
    assert absent.attention_state is AttentionState.FACE_NOT_DETECTED
    assert absent.face_absent_duration_seconds == pytest.approx(2.1)


def test_tracker_reports_pose_unavailable_and_rejects_time_reversal() -> None:
    tracker = DistractionTracker()

    assert tracker.update(face_detected=True, pose=None, timestamp_seconds=1.0).attention_state is AttentionState.POSE_UNAVAILABLE
    with pytest.raises(ValueError, match="monotonic"):
        tracker.update(face_detected=True, pose=FORWARD_POSE, timestamp_seconds=0.5)


def test_default_tracker_requires_five_seconds_of_continuous_head_turn() -> None:
    tracker = DistractionTracker()

    tracker.update(face_detected=True, pose=AWAY_POSE, timestamp_seconds=0.0)
    brief = tracker.update(face_detected=True, pose=AWAY_POSE, timestamp_seconds=4.9)
    away = tracker.update(face_detected=True, pose=AWAY_POSE, timestamp_seconds=5.0)

    assert brief.attention_state is AttentionState.BRIEF_GLANCE
    assert away.attention_state is AttentionState.LOOKING_AWAY
