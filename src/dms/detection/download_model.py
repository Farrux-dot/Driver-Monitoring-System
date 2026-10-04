"""Download the versioned MediaPipe Face Landmarker model for local use."""

from __future__ import annotations

import logging
from pathlib import Path
from urllib.error import URLError
from urllib.request import urlretrieve

from dms.detection.face_landmarks import DEFAULT_MODEL_PATH

LOGGER = logging.getLogger(__name__)
FACE_LANDMARKER_MODEL_URL = (
    "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/"
    "face_landmarker.task"
)


def download_model(destination: Path = DEFAULT_MODEL_PATH) -> Path:
    """Download the model once, preserving an existing local asset."""
    if destination.is_file():
        LOGGER.info("Using existing Face Landmarker model: %s", destination)
        return destination
    destination.parent.mkdir(parents=True, exist_ok=True)
    try:
        urlretrieve(FACE_LANDMARKER_MODEL_URL, destination)
    except URLError as error:
        raise RuntimeError(f"Could not download the Face Landmarker model: {error}") from error
    LOGGER.info("Downloaded Face Landmarker model to %s", destination)
    return destination


def main() -> int:
    """Download the model needed by the Phase 2 preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    try:
        download_model()
    except RuntimeError as error:
        LOGGER.error("Model download failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
