"""Unit tests for head-pose calculations independent of a physical camera."""

import cv2
import numpy as np
import pytest

from dms.detection.face_landmarks import DetectedFace, Landmark
from dms.features.head_pose import (
    FACE_MODEL_POINTS,
    HeadPose,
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


def test_forward_orientation_limits_are_respected() -> None:
    assert is_approximately_forward(HeadPose(20.0, -10.0, 15.0)) is True
    assert is_approximately_forward(HeadPose(30.0, 0.0, 0.0)) is False


def test_head_pose_rejects_invalid_frame_shape() -> None:
    with pytest.raises(ValueError, match="height and width"):
        estimate_head_pose(DetectedFace(()), (480,))
