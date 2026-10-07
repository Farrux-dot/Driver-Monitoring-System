"""Tests for source-checkout runtime path behavior."""

from pathlib import Path

from dms.utils.runtime_paths import resource_path, writable_path


def test_source_runtime_paths_are_anchored_to_working_directory() -> None:
    assert resource_path("configs/desktop_app.json") == Path.cwd() / "configs/desktop_app.json"
    assert writable_path("logs") == Path.cwd() / "logs"
