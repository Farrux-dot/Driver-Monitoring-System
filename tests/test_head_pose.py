"""Unit tests for head-pose calculations independent of a physical camera."""

import cv2
import numpy as np
import pytest

from dms.detection.face_landmarks import DetectedFace, Landmark
from dms.features.head_pose import (
    FACE_MODEL_POINTS,
    HeadPose,
    canonicalize_head_pose,
    estimate_head_pose,
    is_approximately_forward,
    rotation_matrix_to_euler_angles,
)


def test_rotation_matrix_to_euler_angles_for_identity_pose() -> None:
    pose = rotation_matrix_to_euler_angles(np.eye(3))

    assert pose.yaw_degrees == pytest.approx(0.0)
    assert pose.pitch_degrees == pytest.approx(0.0)
    assert pose.roll_degrees == pytest.approx(0.0)


def test_estimate_head_pose_for_projected_forward_face() -> None:
    height, width = 480, 640
    camera_matrix = np.array(((width, 0.0, width / 2.0), (0.0, width, height / 2.0), (0.0, 0.0, 1.0)))
    projected, _ = cv2.projectPoints(FACE_MODEL_POINTS, np.zeros((3, 1)), np.array(((0.0,), (0.0,), (1000.0,))),
                                     camera_matrix, np.zeros((4, 1)))
    landmarks = [Landmark(0.0, 0.0, 0.0) for _ in range(292)]
    for index, point in zip((1, 152, 33, 263, 61, 291), projected.reshape(-1, 2)):
        landmarks[index] = Landmark(float(point[0] / (width - 1)), float(point[1] / (height - 1)), 0.0)

    pose = estimate_head_pose(DetectedFace(tuple(landmarks)), (height, width, 3))

    assert pose.yaw_degrees == pytest.approx(0.0, abs=1.0)
    assert pose.pitch_degrees == pytest.approx(0.0, abs=1.0)
    assert pose.roll_degrees == pytest.approx(0.0, abs=1.0)


def test_face_model_matches_opencv_y_down_camera_convention() -> None:
    nose, chin, left_eye, right_eye, left_mouth, right_mouth = FACE_MODEL_POINTS

    assert chin[1] > nose[1]
    assert left_eye[1] < nose[1]
    assert right_eye[1] < nose[1]
    assert left_mouth[1] > nose[1]
    assert right_mouth[1] > nose[1]
    assert chin[2] > nose[2]
    assert left_eye[2] > nose[2]
    assert right_eye[2] > nose[2]
    assert left_mouth[2] > nose[2]
    assert right_mouth[2] > nose[2]


def test_estimate_head_pose_for_known_yaw_is_not_misread_as_pitch_flip() -> None:
    height, width = 480, 640
    camera_matrix = np.array(((width, 0.0, width / 2.0), (0.0, width, height / 2.0), (0.0, 0.0, 1.0)))
    rotation_vector = np.array(((0.0,), (np.deg2rad(20.0),), (0.0,)))
    projected, _ = cv2.projectPoints(FACE_MODEL_POINTS, rotation_vector, np.array(((0.0,), (0.0,), (1000.0,))),
                                     camera_matrix, np.zeros((4, 1)))
    landmarks = [Landmark(0.0, 0.0, 0.0) for _ in range(292)]
    for index, point in zip((1, 152, 33, 263, 61, 291), projected.reshape(-1, 2)):
        landmarks[index] = Landmark(float(point[0] / (width - 1)), float(point[1] / (height - 1)), 0.0)

    pose = estimate_head_pose(DetectedFace(tuple(landmarks)), (height, width, 3))

    assert abs(pose.yaw_degrees) == pytest.approx(20.0, abs=1.0)
    assert pose.pitch_degrees == pytest.approx(0.0, abs=1.0)


def test_canonicalize_wraps_full_turns_without_relabeling_pitch_flip() -> None:
    pose = canonicalize_head_pose(HeadPose(361.0, -361.0, 540.0))

    assert pose == HeadPose(1.0, -1.0, -180.0)


def test_forward_orientation_limits_are_respected() -> None:
    assert is_approximately_forward(HeadPose(20.0, -10.0, 15.0)) is True
    assert is_approximately_forward(HeadPose(30.0, 0.0, 0.0)) is False


def test_head_pose_rejects_invalid_frame_shape() -> None:
    with pytest.raises(ValueError, match="height and width"):
        estimate_head_pose(DetectedFace(()), (480,))
