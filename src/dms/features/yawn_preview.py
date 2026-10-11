"""Interactive Phase 5 preview of normalized mouth opening and yawn timing."""

from __future__ import annotations

import argparse
import logging
import time
from pathlib import Path

import cv2
import numpy as np

from dms.camera.source import SourceValue, VideoSource, VideoSourceError
from dms.detection.face_landmarks import LandmarkDetectionError, MediaPipeFaceLandmarkerDetector
from dms.features.mouth_analysis import MouthState, YawnStatus, YawnTracker, measure_mouth

LOGGER = logging.getLogger(__name__)
WINDOW_NAME = "DMS Phase 5 - Mouth and Yawn Analysis"


def build_parser() -> argparse.ArgumentParser:
    """Create command-line options for the yawn-analysis preview."""
    parser = argparse.ArgumentParser(description="Preview mouth-opening and yawn observations.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--camera-index", type=int, help="Open this camera index, usually 0.")
    group.add_argument("--video", type=Path, help="Open this video file.")
    parser.add_argument("--width", type=int, help="Requested camera frame width.")
    parser.add_argument("--height", type=int, help="Requested camera frame height.")
    return parser


def _draw_status(frame: np.ndarray, status: YawnStatus, *, ratio: float | None, fps: float,
                 latency_ms: float) -> None:
    """Draw mouth measurements without representing them as a fatigue verdict."""
    color = {MouthState.CLOSED: (0, 255, 0), MouthState.OPEN: (0, 165, 255),
             MouthState.UNKNOWN: (0, 0, 255)}[status.mouth_state]
    cv2.putText(frame, f"MOUTH: {status.mouth_state.value.upper()}", (16, 32),
                cv2.FONT_HERSHEY_SIMPLEX, 0.75, color, 2, cv2.LINE_AA)
    ratio_text = "--" if ratio is None else f"{ratio:.3f}"
    cv2.putText(frame, f"Opening ratio: {ratio_text} | Open: {status.mouth_open_duration_seconds:.2f}s",
                (16, 60), cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, f"Yawn observations: {status.yawn_count}", (16, 88),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, f"FPS: {fps:.1f} | Landmark latency: {latency_ms:.1f} ms", (16, 116),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    if status.sustained_yawn_observed:
        cv2.putText(frame, "SUSTAINED MOUTH OPENING OBSERVED", (16, 144), cv2.FONT_HERSHEY_SIMPLEX,
                    0.6, (0, 0, 255), 2, cv2.LINE_AA)


def run_preview(source: SourceValue, *, width: int | None = None, height: int | None = None) -> None:
    """Show mouth-opening observations until q or Escape is pressed."""
    tracker = YawnTracker()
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
                started_inference = time.perf_counter()
                faces = detector.detect(frame)
                latency_ms = (time.perf_counter() - started_inference) * 1_000
                now = time.perf_counter()
                metrics = measure_mouth(faces[0], frame.shape) if faces else None
                status = tracker.update(metrics.opening_ratio if metrics else None, now)
                frame_count += 1
                _draw_status(frame, status, ratio=metrics.opening_ratio if metrics else None,
                             fps=frame_count / max(now - started_at, 1e-6), latency_ms=latency_ms)
                cv2.imshow(WINDOW_NAME, frame)
                if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                    break
    cv2.destroyAllWindows()


def main() -> int:
    """Parse options and run the interactive yawn preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    args = build_parser().parse_args()
    source: SourceValue = args.video if args.video is not None else args.camera_index
    try:
        run_preview(source, width=args.width, height=args.height)
    except (LandmarkDetectionError, VideoSourceError, ValueError) as error:
        LOGGER.error("Yawn preview failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
