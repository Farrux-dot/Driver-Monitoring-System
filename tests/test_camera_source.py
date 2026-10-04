"""Hardware-independent tests for the video source abstraction."""

from unittest.mock import MagicMock, patch

import numpy as np
import pytest

from dms.camera.source import VideoSource, VideoSourceError


def test_read_requires_open_source() -> None:
    with pytest.raises(VideoSourceError, match="not open"):
        VideoSource(0).read()


@patch("dms.camera.source.cv2.VideoCapture")
def test_open_releases_unavailable_source(capture_factory: MagicMock) -> None:
    capture = capture_factory.return_value
    capture.isOpened.return_value = False

    with pytest.raises(VideoSourceError, match="Unable to open"):
        VideoSource(0).open()

    capture.release.assert_called_once()


@patch("dms.camera.source.cv2.VideoCapture")
def test_open_read_and_close(capture_factory: MagicMock) -> None:
    frame = np.zeros((2, 3, 3), dtype=np.uint8)
    capture = capture_factory.return_value
    capture.isOpened.return_value = True
    capture.read.return_value = (True, frame)
    source = VideoSource(0, width=640, height=480)

    source.open()

    assert source.read() is frame
    capture.set.assert_any_call(3, 640)
    capture.set.assert_any_call(4, 480)
    source.close()
    capture.release.assert_called_once()
