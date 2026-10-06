"""Interactive Phase 6 preview of approximate facial head pose."""

from __future__ import annotations

import argparse
import logging
import time
from pathlib import Path

import cv2
import numpy as np

from dms.camera.source import SourceValue, VideoSource, VideoSourceError
from dms.detection.face_landmarks import LandmarkDetectionError, MediaPipeFaceLandmarkerDetector
from dms.features.head_pose import HeadPose, HeadPoseError, estimate_head_pose, is_approximately_forward

LOGGER = logging.getLogger(__name__)
WINDOW_NAME = "DMS Phase 6 - Head Pose"


def build_parser() -> argparse.ArgumentParser:
    """Create command-line options for the head-pose preview."""
    parser = argparse.ArgumentParser(description="Preview yaw, pitch, and roll estimates.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--camera-index", type=int, help="Open this camera index, usually 0.")
    group.add_argument("--video", type=Path, help="Open this video file.")
    parser.add_argument("--width", type=int, help="Requested camera frame width.")
    parser.add_argument("--height", type=int, help="Requested camera frame height.")
    return parser


def _draw_status(frame: np.ndarray, pose: HeadPose | None, *, fps: float, latency_ms: float) -> None:
    """Draw geometric pose diagnostics without making an attention decision."""
    if pose is None:
        cv2.putText(frame, "HEAD POSE: UNAVAILABLE", (16, 32), cv2.FONT_HERSHEY_SIMPLEX,
                    0.75, (0, 0, 255), 2, cv2.LINE_AA)
    else:
        facing_forward = is_approximately_forward(pose)
        label = "APPROXIMATELY FORWARD" if facing_forward else "OUTSIDE FORWARD RANGE"
        color = (0, 255, 0) if facing_forward else (0, 165, 255)
        cv2.putText(frame, f"HEAD: {label}", (16, 32), cv2.FONT_HERSHEY_SIMPLEX,
                    0.75, color, 2, cv2.LINE_AA)
        cv2.putText(frame, f"Yaw: {pose.yaw_degrees:+.1f} deg | Pitch: {pose.pitch_degrees:+.1f} deg",
                    (16, 60), cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
        cv2.putText(frame, f"Roll: {pose.roll_degrees:+.1f} deg", (16, 88),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, f"FPS: {fps:.1f} | Landmark latency: {latency_ms:.1f} ms", (16, 116),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)


def run_preview(source: SourceValue, *, width: int | None = None, height: int | None = None) -> None:
    """Show head-pose diagnostics until q or Escape is pressed."""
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
                pose = estimate_head_pose(faces[0], frame.shape) if faces else None
                frame_count += 1
                _draw_status(frame, pose, fps=frame_count / max(time.perf_counter() - started_at, 1e-6),
                             latency_ms=latency_ms)
                cv2.imshow(WINDOW_NAME, frame)
                if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                    break
    cv2.destroyAllWindows()


def main() -> int:
    """Parse options and run the interactive head-pose preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    args = build_parser().parse_args()
    source: SourceValue = args.video if args.video is not None else args.camera_index
    try:
        run_preview(source, width=args.width, height=args.height)
    except (HeadPoseError, LandmarkDetectionError, VideoSourceError, ValueError) as error:
        LOGGER.error("Head-pose preview failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
