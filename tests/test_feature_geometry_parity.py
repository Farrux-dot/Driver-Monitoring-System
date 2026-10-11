"""Desktop EAR/MOR verification against the shared Android parity fixture."""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from dms.detection.face_landmarks import DetectedFace, Landmark
from dms.features.eye_analysis import measure_eyes
from dms.features.mouth_analysis import measure_mouth


ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / "shared" / "fixtures" / "facial_feature_geometry_v1.json"


def test_shared_geometry_fixture_matches_desktop_ear_and_mor() -> None:
    fixture = json.loads(FIXTURE.read_text(encoding="utf-8"))

    assert fixture["contract_version"] == "1.0.0"
    for test_case in fixture["cases"]:
        landmarks = [
            Landmark(0.0, 0.0, 0.0)
            for _ in range(fixture["minimum_landmark_count"])
        ]
        for point in test_case["landmarks"]:
            landmarks[point["index"]] = Landmark(point["x"], point["y"], point["z"])

        face = DetectedFace(tuple(landmarks))
        frame_shape = (test_case["image_height"], test_case["image_width"], 3)
        eyes = measure_eyes(face, frame_shape)
        mouth = measure_mouth(face, frame_shape)
        expected = test_case["expected"]

        assert eyes.left_ear == pytest.approx(expected["left_ear"], abs=1e-12)
        assert eyes.right_ear == pytest.approx(expected["right_ear"], abs=1e-12)
        assert eyes.average_ear == pytest.approx(expected["average_ear"], abs=1e-12)
        assert mouth.opening_ratio == pytest.approx(expected["mor"], abs=1e-12)
