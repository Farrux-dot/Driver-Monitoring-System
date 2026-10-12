"""Cross-platform contract and golden-fixture parity tests."""

from __future__ import annotations

import hashlib
import json
from datetime import datetime
from pathlib import Path
from typing import Any

import numpy as np
import pytest
from jsonschema import Draft202012Validator, FormatChecker

from dms.alerts.manager import AlertLevel
from dms.features.eye_analysis import (
    LEFT_EYE_INDICES,
    RIGHT_EYE_INDICES,
    EyeClosureStatus,
    EyeClosureTracker,
    EyeState,
)
from dms.features.head_pose import FACE_MODEL_POINTS, POSE_LANDMARK_INDICES, HeadPose
from dms.features.mouth_analysis import (
    LEFT_MOUTH_CORNER_INDEX,
    LOWER_LIP_CENTER_INDEX,
    RIGHT_MOUTH_CORNER_INDEX,
    UPPER_LIP_CENTER_INDEX,
    MouthState,
    YawnTracker,
)
from dms.monitoring.distraction import AttentionState, DistractionTracker
from dms.monitoring.drowsiness import DrowsinessMonitor, DrowsinessState
from dms.monitoring.risk_engine import RiskLevel


ROOT = Path(__file__).resolve().parents[1]
CONTRACTS = ROOT / "shared" / "contracts"
FIXTURES = ROOT / "shared" / "fixtures"


def _json(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


def _simple_yaml(path: Path) -> dict[str, object]:
    """Read the repository's intentionally flat scalar YAML config files."""
    values: dict[str, object] = {}
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.split("#", 1)[0].strip()
        if not line:
            continue
        key, raw_value = (part.strip() for part in line.split(":", 1))
        if raw_value.lower() in {"true", "false"}:
            value: object = raw_value.lower() == "true"
        else:
            try:
                value = float(raw_value)
            except ValueError:
                value = raw_value
        values[key] = value
    return values


def test_canonical_observation_fixture_has_exact_required_top_level_fields() -> None:
    schema = _json(CONTRACTS / "dms-observation-v1.schema.json")
    observation = _json(FIXTURES / "canonical_observation_v1.json")

    Draft202012Validator.check_schema(schema)
    Draft202012Validator(schema, format_checker=FormatChecker()).validate(observation)
    assert set(observation) == set(schema["required"])
    assert observation["schema_version"] == schema["properties"]["schema_version"]["const"]
    assert observation["config_version"] == schema["properties"]["config_version"]["const"]
    assert observation["record_type"] == "observation"
    assert observation["timestamp_utc"].endswith("Z")
    assert datetime.fromisoformat(observation["timestamp_utc"].replace("Z", "+00:00")).utcoffset().total_seconds() == 0
    assert observation["rule_engine_output"]["risk_state"] == "monitoring_limited"
    assert "label" not in observation
    assert "ground_truth" not in observation


def test_canonical_session_start_fixture_matches_schema() -> None:
    schema = _json(CONTRACTS / "dms-session-start-v1.schema.json")
    session_start = _json(FIXTURES / "canonical_session_start_v1.json")

    Draft202012Validator.check_schema(schema)
    Draft202012Validator(schema, format_checker=FormatChecker()).validate(session_start)
    assert set(session_start) == set(schema["required"])
    assert session_start["record_type"] == "session_start"
    assert session_start["elapsed_ms"] == 0
    assert session_start["model"]["asset_id"] is None
    assert session_start["model"]["sha256"] is None


def test_behavior_contract_matches_desktop_configuration() -> None:
    contract = _json(CONTRACTS / "behavior-v1.json")
    eye = _simple_yaml(ROOT / "configs" / "eye_detection.yaml")
    mouth = _simple_yaml(ROOT / "configs" / "yawn_detection.yaml")
    drowsiness = _simple_yaml(ROOT / "configs" / "drowsiness_observation.yaml")
    distraction = _simple_yaml(ROOT / "configs" / "distraction_observation.yaml")
    alerts = _simple_yaml(ROOT / "configs" / "alerts.yaml")
    risk = _simple_yaml(ROOT / "configs" / "risk_engine.yaml")
    desktop = _json(ROOT / "configs" / "desktop_app.json")

    assert contract["eye"] == {
        "closed_ear_threshold": eye["eye_closed_ear_threshold"],
        "minimum_blink_duration_s": eye["minimum_blink_duration_seconds"],
        "prolonged_eye_closure_s": eye["prolonged_eye_closure_seconds"],
    }
    assert contract["mouth"] == {
        "open_mor_threshold": mouth["mouth_opening_ratio_threshold"],
        "minimum_yawn_duration_s": mouth["minimum_yawn_duration_seconds"],
    }
    assert contract["drowsiness"]["perclos_window_s"] == drowsiness["perclos_window_seconds"]
    assert contract["drowsiness"]["minimum_observed_s"] == drowsiness["minimum_observed_seconds"]
    assert contract["drowsiness"]["elevated_perclos_threshold"] == drowsiness["elevated_perclos_threshold"]
    assert contract["drowsiness"]["high_perclos_threshold"] == drowsiness["high_perclos_threshold"]
    assert contract["drowsiness"]["prolonged_closure_reference_s"] == drowsiness["prolonged_closure_reference_seconds"]
    assert contract["drowsiness"]["elevated_score_threshold"] == drowsiness["elevated_score_threshold"]
    assert contract["drowsiness"]["high_score_threshold"] == drowsiness["high_score_threshold"]
    assert contract["drowsiness"]["confirmed_open_recovery_s"] == (
        drowsiness["confirmed_open_recovery_seconds"]
    )
    assert contract["attention"]["looking_away_persistence_s"] == distraction["brief_glance_grace_seconds"]
    assert contract["attention"]["looking_away_persistence_s"] == desktop["monitoring"]["looking_away_persistence_seconds"]
    assert contract["attention"]["face_absence_persistence_s"] == distraction["face_absence_threshold_seconds"]
    assert contract["attention"]["maximum_forward_yaw_deg"] == distraction["maximum_forward_yaw_degrees"]
    assert contract["attention"]["maximum_forward_pitch_deg"] == distraction["maximum_forward_pitch_degrees"]
    assert contract["attention"]["maximum_forward_roll_deg"] == distraction["maximum_forward_roll_degrees"]
    assert contract["risk"]["continuous_looking_away_high_risk_s"] == risk["continuous_looking_away_high_risk_seconds"]
    assert contract["risk"]["historical_perclos_risk_hold_s"] == (
        risk["historical_perclos_risk_hold_seconds"]
    )
    assert contract["alerts"]["audio_escalation_delay_s"] == alerts["audio_escalation_delay_seconds"]
    assert contract["alerts"]["level_2_audio_cooldown_s"] == alerts["audio_cooldown_seconds"]
    assert contract["alerts"]["level_3_audio_cooldown_s"] == alerts["level_3_audio_cooldown_seconds"]
    assert contract["alerts"]["recent_cleared_event_hold_s"] == desktop["alerts"]["visual_hold_seconds"]


def test_contract_enums_match_desktop_enums() -> None:
    enums = _json(CONTRACTS / "behavior-v1.json")["enums"]

    assert enums["eye_state"] == [state.value for state in EyeState]
    assert enums["mouth_state"] == [state.value for state in MouthState]
    assert enums["attention_state"] == [state.value for state in AttentionState]
    assert enums["drowsiness_state"] == [state.value for state in DrowsinessState]
    assert enums["risk_state"] == [state.value for state in RiskLevel]
    assert enums["alert_level"] == [int(level) for level in AlertLevel]


def test_landmark_contract_matches_desktop_geometry() -> None:
    contract = _json(CONTRACTS / "landmarks-v1.json")

    assert contract["eyes"]["anatomical_left"] == list(LEFT_EYE_INDICES)
    assert contract["eyes"]["anatomical_right"] == list(RIGHT_EYE_INDICES)
    assert contract["mouth"] == {
        "upper_lip_center": UPPER_LIP_CENTER_INDEX,
        "lower_lip_center": LOWER_LIP_CENTER_INDEX,
        "left_corner": LEFT_MOUTH_CORNER_INDEX,
        "right_corner": RIGHT_MOUTH_CORNER_INDEX,
        "mor_definition": "lip_center_distance_divided_by_corner_distance",
    }
    assert contract["head_pose"]["landmark_indices"] == list(POSE_LANDMARK_INDICES)
    np.testing.assert_allclose(contract["head_pose"]["face_model_points"], FACE_MODEL_POINTS)
    assert contract["head_pose"]["forward_reference_deg"] == {"yaw": 0.0, "pitch": 0.0, "roll": 0.0}


def test_android_face_landmarker_asset_matches_pinned_contract() -> None:
    model = _json(CONTRACTS / "landmarks-v1.json")["model_asset"]
    asset = ROOT / "android" / "app" / "src" / "main" / "assets" / model["file_name"]

    assert model["status"] == "pinned_for_android"
    assert model["version"] == "float16/1"
    assert model["license"] == "Apache-2.0"
    assert model["tasks_vision_version"] == "1.1.0"
    assert asset.stat().st_size == model["size_bytes"]
    assert hashlib.sha256(asset.read_bytes()).hexdigest() == model["sha256"]


def test_eye_timeline_matches_desktop_tracker() -> None:
    behavior = _json(CONTRACTS / "behavior-v1.json")["eye"]
    fixture = _json(FIXTURES / "eye_closure_timeline_v1.json")
    tracker = EyeClosureTracker(
        closed_ear_threshold=behavior["closed_ear_threshold"],
        minimum_blink_duration_seconds=behavior["minimum_blink_duration_s"],
        prolonged_eye_closure_seconds=behavior["prolonged_eye_closure_s"],
    )

    for sample in fixture["samples"]:
        actual = tracker.update(sample["input"]["average_ear"], sample["timestamp_s"])
        expected = sample["expected"]
        assert actual.eye_state.value == expected["eye_state"]
        assert actual.eye_closure_duration_seconds == pytest.approx(expected["eye_closure_duration_s"])
        assert actual.blink_count == expected["blink_count"]
        if expected["last_blink_duration_s"] is None:
            assert actual.last_blink_duration_seconds is None
        else:
            assert actual.last_blink_duration_seconds == pytest.approx(expected["last_blink_duration_s"])
        assert actual.prolonged_eye_closure is expected["prolonged_eye_closure"]


def test_yawn_timeline_matches_desktop_tracker() -> None:
    behavior = _json(CONTRACTS / "behavior-v1.json")["mouth"]
    fixture = _json(FIXTURES / "yawn_timeline_v1.json")
    tracker = YawnTracker(
        opening_ratio_threshold=behavior["open_mor_threshold"],
        minimum_yawn_duration_seconds=behavior["minimum_yawn_duration_s"],
    )

    for sample in fixture["samples"]:
        actual = tracker.update(sample["input"]["mor"], sample["timestamp_s"])
        expected = sample["expected"]
        assert actual.mouth_state.value == expected["mouth_state"]
        assert actual.mouth_open_duration_seconds == pytest.approx(expected["mouth_open_duration_s"])
        assert actual.yawn_count == expected["yawn_count"]
        if expected["last_yawn_duration_s"] is None:
            assert actual.last_yawn_duration_seconds is None
        else:
            assert actual.last_yawn_duration_seconds == pytest.approx(expected["last_yawn_duration_s"])
        assert actual.sustained_yawn_observed is expected["sustained_yawn_observed"]


def test_perclos_timeline_matches_desktop_monitor() -> None:
    behavior = _json(CONTRACTS / "behavior-v1.json")["drowsiness"]
    fixture = _json(FIXTURES / "perclos_timeline_v1.json")
    monitor = DrowsinessMonitor(
        perclos_window_seconds=behavior["perclos_window_s"],
        minimum_observed_seconds=behavior["minimum_observed_s"],
    )
    for sample in fixture["samples"]:
        timestamp = sample["timestamp_s"]
        eye_state = EyeState(sample["input"]["eye_state"])
        status = EyeClosureStatus(
            eye_state=eye_state,
            eye_closure_duration_seconds=0.0,
            blink_count=0,
            last_blink_duration_seconds=None,
            prolonged_eye_closure=False,
        )
        actual = monitor.update(status, timestamp)
        expected = sample["expected"]
        if expected["perclos"] is None:
            assert actual.perclos is None
        else:
            assert actual.perclos == pytest.approx(expected["perclos"])
        assert actual.observed_seconds == pytest.approx(expected["observed_s"])
        assert actual.coverage == pytest.approx(expected["coverage"])
        actual_closed = 0.0 if actual.perclos is None else actual.perclos * actual.observed_seconds
        assert actual_closed == pytest.approx(expected["closed_s"])


def test_attention_timeline_matches_desktop_tracker() -> None:
    behavior = _json(CONTRACTS / "behavior-v1.json")["attention"]
    fixture = _json(FIXTURES / "attention_timeline_v1.json")
    tracker = DistractionTracker(
        brief_glance_grace_seconds=behavior["looking_away_persistence_s"],
        face_absence_threshold_seconds=behavior["face_absence_persistence_s"],
        maximum_yaw_degrees=behavior["maximum_forward_yaw_deg"],
        maximum_pitch_degrees=behavior["maximum_forward_pitch_deg"],
        maximum_roll_degrees=behavior["maximum_forward_roll_deg"],
    )

    for sample in fixture["samples"]:
        raw_pose = sample["input"]["pose_deg"]
        pose = None if raw_pose is None else HeadPose(raw_pose["yaw"], raw_pose["pitch"], raw_pose["roll"])
        actual = tracker.update(
            face_detected=sample["input"]["face_detected"],
            pose=pose,
            timestamp_seconds=sample["timestamp_s"],
        )
        expected = sample["expected"]
        assert actual.attention_state.value == expected["attention_state"]
        assert actual.looking_away_duration_seconds == pytest.approx(expected["looking_away_duration_s"])
        assert actual.face_absent_duration_seconds == pytest.approx(expected["face_absent_duration_s"])
