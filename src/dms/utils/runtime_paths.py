"""Resolve bundled read-only resources and writable application paths."""

from __future__ import annotations

from pathlib import Path
import sys


def resource_path(relative_path: str | Path) -> Path:
    """Return a resource path in source checkout or a PyInstaller bundle."""
    bundle_root = getattr(sys, "_MEIPASS", None)
    base = Path(bundle_root) if bundle_root is not None else Path.cwd()
    return base / relative_path


def writable_path(relative_path: str | Path) -> Path:
    """Return a path beside the executable, or below the source checkout."""
    base = Path(sys.executable).resolve().parent if getattr(sys, "frozen", False) else Path.cwd()
    return base / relative_path
