"""OpenCV video-source abstraction used by the real-time pipeline."""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Union

import cv2
import numpy as np

SourceValue = Union[int, Path, str]


class VideoSourceError(RuntimeError):
    """Raised when a requested video source cannot be opened or read."""


@dataclass
class VideoSource:
    """Manage one OpenCV camera or video-file capture resource."""

    source: SourceValue
    width: int | None = None
    height: int | None = None

    def __post_init__(self) -> None:
        self._capture: cv2.VideoCapture | None = None

    def open(self) -> None:
        """Open the configured capture device and apply optional dimensions."""
        if self._capture is not None:
            return
        capture = cv2.VideoCapture(str(self.source) if isinstance(self.source, Path) else self.source)
        if self.width is not None:
            capture.set(cv2.CAP_PROP_FRAME_WIDTH, self.width)
        if self.height is not None:
            capture.set(cv2.CAP_PROP_FRAME_HEIGHT, self.height)
        if not capture.isOpened():
            capture.release()
            raise VideoSourceError(f"Unable to open video source: {self.source!r}")
        self._capture = capture

    def read(self) -> np.ndarray:
        """Return the next BGR frame or raise when no frame is available."""
        if self._capture is None:
            raise VideoSourceError("Video source is not open. Call open() first.")
        ok, frame = self._capture.read()
        if not ok or frame is None:
            raise VideoSourceError("Unable to read a frame from the video source.")
        return frame

    def close(self) -> None:
        """Release the capture resource. Safe to call more than once."""
        if self._capture is not None:
            self._capture.release()
            self._capture = None

    def __enter__(self) -> "VideoSource":
        self.open()
        return self

    def __exit__(self, *_: object) -> None:
        self.close()
