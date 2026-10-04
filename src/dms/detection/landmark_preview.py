"""Interactive debugging preview for Phase 2 facial-landmark detection."""

from __future__ import annotations

import argparse
import logging
import time
from pathlib import Path

import cv2

from dms.camera.source import SourceValue, VideoSource, VideoSourceError
from dms.detection.face_landmarks import (
    LandmarkDetectionError,
    MediaPipeFaceLandmarkerDetector,
    draw_landmarks,
)

LOGGER = logging.getLogger(__name__)
WINDOW_NAME = "DMS Phase 2 - Facial Landmarks"


def build_parser() -> argparse.ArgumentParser:
    """Create command-line options for the landmark preview."""
    parser = argparse.ArgumentParser(description="Preview MediaPipe facial landmarks.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--camera-index", type=int, help="Open this camera index, usually 0.")
    group.add_argument("--video", type=Path, help="Open this video file.")
    parser.add_argument("--width", type=int, help="Requested camera frame width.")
    parser.add_argument("--height", type=int, help="Requested camera frame height.")
    return parser


def _draw_status(frame: object, *, faces_detected: int, fps: float, latency_ms: float) -> None:
    """Draw diagnostic status without assigning a driver state."""
    message = "FACE DETECTED" if faces_detected else "FACE NOT DETECTED"
    color = (0, 255, 0) if faces_detected else (0, 0, 255)
    cv2.putText(frame, message, (16, 32), cv2.FONT_HERSHEY_SIMPLEX, 0.75, color, 2, cv2.LINE_AA)
    cv2.putText(frame, f"FPS: {fps:.1f} | Landmark latency: {latency_ms:.1f} ms", (16, 62),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)


def run_preview(source: SourceValue, *, width: int | None = None, height: int | None = None) -> None:
    """Display landmarks for a camera or video source until q or Escape is pressed."""
    started_at = time.perf_counter()
    frame_count = 0
    with VideoSource(source, width=width, height=height) as video_source:
        with MediaPipeFaceLandmarkerDetector() as detector:
            while True:
                try:
                    frame = video_source.read()
                except VideoSourceError:
                    LOGGER.info("Video source ended after %s frame(s).", frame_count)
                    break
                inference_started = time.perf_counter()
                faces = detector.detect(frame)
                latency_ms = (time.perf_counter() - inference_started) * 1_000
                for face in faces:
                    draw_landmarks(frame, face)
                frame_count += 1
                fps = frame_count / max(time.perf_counter() - started_at, 1e-6)
                _draw_status(frame, faces_detected=len(faces), fps=fps, latency_ms=latency_ms)
                cv2.imshow(WINDOW_NAME, frame)
                if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                    break
    cv2.destroyAllWindows()


def main() -> int:
    """Parse options and run the interactive landmark preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    args = build_parser().parse_args()
    source: SourceValue = args.video if args.video is not None else args.camera_index
    try:
        run_preview(source, width=args.width, height=args.height)
    except (LandmarkDetectionError, VideoSourceError, ValueError) as error:
        LOGGER.error("Landmark preview failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
