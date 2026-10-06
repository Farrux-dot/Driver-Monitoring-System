"""Best-effort local audio output for the Windows prototype preview."""

from __future__ import annotations

import logging

LOGGER = logging.getLogger(__name__)


def play_warning_sound() -> None:
    """Request one non-blocking platform warning sound when available."""
    try:
        import winsound
        winsound.MessageBeep(winsound.MB_ICONEXCLAMATION)
    except (ImportError, RuntimeError) as error:
        LOGGER.warning("Audio warning unavailable: %s", error)
