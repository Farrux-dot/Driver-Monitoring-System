"""Tests for Desktop App V1 configuration validation."""

import json
from pathlib import Path

import pytest

from dms.desktop.config import load_desktop_settings


def test_load_desktop_settings_reads_supported_values(tmp_path: Path) -> None:
    path = tmp_path / "desktop.json"
    path.write_text(json.dumps({
        "camera_index": 1,
        "display": {"preview_width": 800, "preview_height": 600, "developer_mode_default": True},
        "logging": {"directory": "session_logs", "log_every_frame": False},
    }), encoding="utf-8")

    settings = load_desktop_settings(path)

    assert settings.camera_index == 1
    assert (settings.preview_width, settings.preview_height) == (800, 600)
    assert settings.log_directory == Path.cwd() / "session_logs"
    assert settings.log_every_frame is False
    assert settings.developer_mode_default is True
    assert settings.visual_alert_hold_seconds == 2.0
    assert settings.looking_away_persistence_seconds == 5.0


def test_load_desktop_settings_rejects_invalid_camera_index(tmp_path: Path) -> None:
    path = tmp_path / "desktop.json"
    path.write_text(json.dumps({
        "camera_index": -1,
        "display": {"preview_width": 800, "preview_height": 600, "developer_mode_default": False},
        "logging": {"directory": "logs", "log_every_frame": True},
    }), encoding="utf-8")

    with pytest.raises(ValueError, match="camera_index"):
        load_desktop_settings(path)
