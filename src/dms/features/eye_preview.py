"""Interactive Phase 3 preview for eye openness and closure timing."""

from __future__ import annotations

import argparse
import logging
import time
from pathlib import Path

import cv2
import numpy as np

from dms.camera.source import SourceValue, VideoSource, VideoSourceError
from dms.detection.face_landmarks import LandmarkDetectionError, MediaPipeFaceLandmarkerDetector
from dms.features.eye_analysis import EyeClosureStatus, EyeClosureTracker, EyeState, measure_eyes

LOGGER = logging.getLogger(__name__)
WINDOW_NAME = "DMS Phase 3 - Eye Analysis"


def build_parser() -> argparse.ArgumentParser:
    """Create command-line options for the eye-analysis preview."""
    parser = argparse.ArgumentParser(description="Preview EAR and eye-closure observations.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--camera-index", type=int, help="Open this camera index, usually 0.")
    group.add_argument("--video", type=Path, help="Open this video file.")
    parser.add_argument("--width", type=int, help="Requested camera frame width.")
    parser.add_argument("--height", type=int, help="Requested camera frame height.")
    return parser


def _draw_status(frame: np.ndarray, *, status: EyeClosureStatus, left_ear: float | None,
                 right_ear: float | None, fps: float, latency_ms: float) -> None:
    """Draw measurements and temporal observations without assigning risk."""
    state_color = {
        EyeState.OPEN: (0, 255, 0),
        EyeState.CLOSED: (0, 165, 255),
        EyeState.UNKNOWN: (0, 0, 255),
    }[status.eye_state]
    cv2.putText(frame, f"EYES: {status.eye_state.value.upper()}", (16, 32), cv2.FONT_HERSHEY_SIMPLEX,
                0.75, state_color, 2, cv2.LINE_AA)
    if left_ear is not None and right_ear is not None:
        cv2.putText(frame, f"EAR L/R: {left_ear:.3f} / {right_ear:.3f}", (16, 60),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, f"Closure: {status.eye_closure_duration_seconds:.2f}s | Blinks: {status.blink_count}",
                (16, 88), cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, f"FPS: {fps:.1f} | Landmark latency: {latency_ms:.1f} ms", (16, 116),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    if status.prolonged_eye_closure:
        cv2.putText(frame, "PROLONGED EYE CLOSURE OBSERVED", (16, 146), cv2.FONT_HERSHEY_SIMPLEX,
                    0.6, (0, 0, 255), 2, cv2.LINE_AA)


def run_preview(source: SourceValue, *, width: int | None = None, height: int | None = None) -> None:
    """Show live eye metrics until q or Escape is pressed."""
    tracker = EyeClosureTracker()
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
                now = time.perf_counter()
                metrics = measure_eyes(faces[0], frame.shape) if faces else None
                status = tracker.update(
                    metrics.bilateral_closure_ear if metrics else None,
                    now,
                )
                frame_count += 1
                fps = frame_count / max(now - started_at, 1e-6)
                _draw_status(
                    frame,
                    status=status,
                    left_ear=metrics.left_ear if metrics else None,
                    right_ear=metrics.right_ear if metrics else None,
                    fps=fps,
                    latency_ms=latency_ms,
                )
                cv2.imshow(WINDOW_NAME, frame)
                if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                    break
    cv2.destroyAllWindows()


def main() -> int:
    """Parse options and run the interactive eye-analysis preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    args = build_parser().parse_args()
    source: SourceValue = args.video if args.video is not None else args.camera_index
    try:
        run_preview(source, width=args.width, height=args.height)
    except (LandmarkDetectionError, VideoSourceError, ValueError) as error:
        LOGGER.error("Eye-analysis preview failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
