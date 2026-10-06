"""Approximate 3D head-pose estimation from MediaPipe facial landmarks."""

from __future__ import annotations

from dataclasses import dataclass
from math import atan2, degrees, hypot, isfinite

import cv2
import numpy as np

from dms.detection.face_landmarks import DetectedFace

# Nose tip, chin, outer eye corners, and mouth corners. Coordinates use the
# OpenCV camera convention: X right, Y down, Z forward. The 3D values are an
# approximate generic face model in millimetre-like units, not biometric data.
POSE_LANDMARK_INDICES = (1, 152, 33, 263, 61, 291)
FACE_MODEL_POINTS = np.array([
    (0.0, 0.0, 0.0),
    (0.0, 63.6, 12.5),
    (-43.3, -32.7, 26.0),
    (43.3, -32.7, 26.0),
    (-28.9, 28.9, 24.1),
    (28.9, 28.9, 24.1),
], dtype=np.float64)


class HeadPoseError(RuntimeError):
    """Raised when head pose cannot be estimated from the supplied frame."""


@dataclass(frozen=True)
class HeadPose:
    """Estimated face rotation in camera coordinates, expressed in degrees."""

    yaw_degrees: float
    pitch_degrees: float
    roll_degrees: float


def estimate_head_pose(face: DetectedFace, frame_shape: tuple[int, ...]) -> HeadPose:
    """Estimate yaw, pitch, and roll using landmark geometry and `solvePnP`."""
    if len(frame_shape) < 2:
        raise ValueError("frame_shape must contain height and width.")
    height, width = frame_shape[:2]
    if height < 1 or width < 1:
        raise ValueError("frame dimensions must be positive.")
    try:
        image_points = np.array([
            (face.landmarks[index].x * (width - 1), face.landmarks[index].y * (height - 1))
            for index in POSE_LANDMARK_INDICES
        ], dtype=np.float64)
    except IndexError as error:
        raise HeadPoseError("Face landmarks do not include the required head-pose indices.") from error

    focal_length = float(width)
    camera_matrix = np.array([
        (focal_length, 0.0, width / 2.0),
        (0.0, focal_length, height / 2.0),
        (0.0, 0.0, 1.0),
    ], dtype=np.float64)
    success, rotation_vector, _ = cv2.solvePnP(
        FACE_MODEL_POINTS,
        image_points,
        camera_matrix,
        np.zeros((4, 1), dtype=np.float64),
        flags=cv2.SOLVEPNP_ITERATIVE,
    )
    if not success:
        raise HeadPoseError("OpenCV could not estimate head pose from the landmarks.")
    rotation_matrix, _ = cv2.Rodrigues(rotation_vector)
    return rotation_matrix_to_euler_angles(rotation_matrix)


def rotation_matrix_to_euler_angles(rotation_matrix: np.ndarray) -> HeadPose:
    """Convert a 3×3 rotation matrix to canonical pitch, yaw, and roll angles."""
    if rotation_matrix.shape != (3, 3):
        raise ValueError("rotation_matrix must have shape (3, 3).")
    horizontal_scale = hypot(rotation_matrix[0, 0], rotation_matrix[1, 0])
    pitch = degrees(atan2(rotation_matrix[2, 1], rotation_matrix[2, 2]))
    yaw = degrees(atan2(-rotation_matrix[2, 0], horizontal_scale))
    roll = degrees(atan2(rotation_matrix[1, 0], rotation_matrix[0, 0]))
    return canonicalize_head_pose(HeadPose(yaw_degrees=yaw, pitch_degrees=pitch, roll_degrees=roll))


def canonicalize_head_pose(pose: HeadPose) -> HeadPose:
    """Wrap pose angles to [-180, 180) before they reach monitoring logic.

    This makes equivalent full-turn representations stable. It intentionally
    does not reinterpret a near-180° pitch as forward; that symptom must be
    corrected through consistent 3D-model and camera coordinate conventions.
    """
    angles = (pose.yaw_degrees, pose.pitch_degrees, pose.roll_degrees)
    if not all(isfinite(angle) for angle in angles):
        raise ValueError("Head-pose angles must be finite.")
    return HeadPose(*(_wrap_angle_degrees(angle) for angle in angles))


def _wrap_angle_degrees(angle: float) -> float:
    """Wrap one angle to the half-open canonical interval [-180, 180)."""
    return (angle + 180.0) % 360.0 - 180.0


def is_approximately_forward(
    pose: HeadPose,
    *,
    maximum_yaw_degrees: float = 25.0,
    maximum_pitch_degrees: float = 20.0,
    maximum_roll_degrees: float = 25.0,
) -> bool:
    """Return whether the estimated rotation is within initial forward limits."""
    if min(maximum_yaw_degrees, maximum_pitch_degrees, maximum_roll_degrees) <= 0:
        raise ValueError("Forward-orientation limits must be positive.")
    return (
        abs(pose.yaw_degrees) <= maximum_yaw_degrees
        and abs(pose.pitch_degrees) <= maximum_pitch_degrees
        and abs(pose.roll_degrees) <= maximum_roll_degrees
    )
