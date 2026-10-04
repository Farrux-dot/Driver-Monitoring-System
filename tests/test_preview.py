"""Tests for camera preview input validation."""

import pytest

from dms.camera.preview import run_preview


def test_preview_rejects_non_positive_frame_limit() -> None:
    with pytest.raises(ValueError, match="at least 1"):
        run_preview(0, display=False, max_frames=0)
