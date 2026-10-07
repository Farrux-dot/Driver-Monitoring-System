"""Versioned, GUI-independent settings for Desktop App V1."""

from __future__ import annotations

from dataclasses import dataclass
import json
from pathlib import Path

from dms.utils.runtime_paths import resource_path, writable_path


DEFAULT_SETTINGS_PATH = resource_path("configs/desktop_app.json")


@dataclass(frozen=True)
class DesktopSettings:
    """Small, intentionally limited set of Desktop App V1 settings."""

    camera_index: int = 0
    preview_width: int = 640
    preview_height: int = 480
    log_directory: Path = Path("logs")
    log_every_frame: bool = True
    developer_mode_default: bool = False
    visual_alert_hold_seconds: float = 2.0
    looking_away_persistence_seconds: float = 5.0


def load_desktop_settings(path: Path = DEFAULT_SETTINGS_PATH) -> DesktopSettings:
    """Load and validate desktop settings without coupling them to Tkinter."""
    if not path.is_file():
        raise ValueError(f"Desktop settings file is missing: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as error:
        raise ValueError(f"Desktop settings file is not valid JSON: {path}") from error
    try:
        camera_index = raw["camera_index"]
        display = raw["display"]
        logging_settings = raw["logging"]
        settings = DesktopSettings(
            camera_index=camera_index,
            preview_width=display["preview_width"],
            preview_height=display["preview_height"],
            log_directory=_resolve_log_directory(Path(logging_settings["directory"])),
            log_every_frame=logging_settings["log_every_frame"],
            developer_mode_default=display["developer_mode_default"],
            visual_alert_hold_seconds=raw.get("alerts", {}).get("visual_hold_seconds", 2.0),
            looking_away_persistence_seconds=(
                raw.get("monitoring", {}).get("looking_away_persistence_seconds", 5.0)
            ),
        )
    except (KeyError, TypeError) as error:
        raise ValueError("Desktop settings are missing a required field.") from error
    if not isinstance(settings.camera_index, int) or settings.camera_index < 0:
        raise ValueError("camera_index must be a non-negative integer.")
    if min(settings.preview_width, settings.preview_height) <= 0:
        raise ValueError("Preview dimensions must be positive.")
    if not isinstance(settings.log_every_frame, bool):
        raise ValueError("logging.log_every_frame must be a boolean.")
    if not isinstance(settings.developer_mode_default, bool):
        raise ValueError("display.developer_mode_default must be a boolean.")
    if isinstance(settings.visual_alert_hold_seconds, bool) \
            or not isinstance(settings.visual_alert_hold_seconds, (int, float)) \
            or settings.visual_alert_hold_seconds <= 0:
        raise ValueError("alerts.visual_hold_seconds must be positive.")
    if isinstance(settings.looking_away_persistence_seconds, bool) \
            or not isinstance(settings.looking_away_persistence_seconds, (int, float)) \
            or settings.looking_away_persistence_seconds <= 0:
        raise ValueError("monitoring.looking_away_persistence_seconds must be positive.")
    return settings


def _resolve_log_directory(path: Path) -> Path:
    """Keep absolute choices intact and anchor relative logs beside the app."""
    return path if path.is_absolute() else writable_path(path)
