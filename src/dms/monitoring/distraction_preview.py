"""Interactive Phase 7 preview of temporal distraction observations."""

from __future__ import annotations

import argparse
import logging
import time
from pathlib import Path

import cv2
import numpy as np

from dms.camera.source import SourceValue, VideoSource, VideoSourceError
from dms.detection.face_landmarks import LandmarkDetectionError, MediaPipeFaceLandmarkerDetector
from dms.features.head_pose import HeadPoseError, estimate_head_pose
from dms.monitoring.distraction import AttentionState, DistractionObservation, DistractionTracker

LOGGER = logging.getLogger(__name__)
WINDOW_NAME = "DMS Phase 7 - Distraction Observations"


def build_parser() -> argparse.ArgumentParser:
    """Create command-line options for the distraction preview."""
    parser = argparse.ArgumentParser(description="Preview temporal head-orientation observations.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--camera-index", type=int, help="Open this camera index, usually 0.")
    group.add_argument("--video", type=Path, help="Open this video file.")
    parser.add_argument("--width", type=int, help="Requested camera frame width.")
    parser.add_argument("--height", type=int, help="Requested camera frame height.")
    return parser


def _draw_status(frame: np.ndarray, observation: DistractionObservation, *, fps: float,
                 latency_ms: float) -> None:
    """Draw duration-qualified head and face observations without an alert."""
    colors = {
        AttentionState.FORWARD: (0, 255, 0),
        AttentionState.BRIEF_GLANCE: (0, 255, 255),
        AttentionState.LOOKING_AWAY: (0, 165, 255),
        AttentionState.BRIEF_FACE_LOSS: (0, 255, 255),
        AttentionState.FACE_NOT_DETECTED: (0, 0, 255),
        AttentionState.POSE_UNAVAILABLE: (0, 0, 255),
    }
    cv2.putText(frame, f"OBSERVATION: {observation.attention_state.value.upper()}", (16, 32),
                cv2.FONT_HERSHEY_SIMPLEX, 0.7, colors[observation.attention_state], 2, cv2.LINE_AA)
    cv2.putText(frame, f"Away: {observation.looking_away_duration_seconds:.2f}s | "
                       f"Face absent: {observation.face_absent_duration_seconds:.2f}s", (16, 60),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    if observation.pose is not None:
        cv2.putText(frame, f"Yaw: {observation.pose.yaw_degrees:+.1f} | "
                           f"Pitch: {observation.pose.pitch_degrees:+.1f} | "
                           f"Roll: {observation.pose.roll_degrees:+.1f}", (16, 88),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, "Gaze is not used", (16, 116), cv2.FONT_HERSHEY_SIMPLEX,
                0.6, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, f"FPS: {fps:.1f} | Landmark latency: {latency_ms:.1f} ms", (16, 144),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)


def run_preview(source: SourceValue, *, width: int | None = None, height: int | None = None) -> None:
    """Show temporal head-orientation observations until q or Escape is pressed."""
    tracker = DistractionTracker()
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
                pose = None
                if faces:
                    try:
                        pose = estimate_head_pose(faces[0], frame.shape)
                    except HeadPoseError:
                        LOGGER.debug("Head pose unavailable for this frame.")
                now = time.perf_counter()
                observation = tracker.update(face_detected=bool(faces), pose=pose, timestamp_seconds=now)
                frame_count += 1
                _draw_status(frame, observation, fps=frame_count / max(now - started_at, 1e-6),
                             latency_ms=latency_ms)
                cv2.imshow(WINDOW_NAME, frame)
                if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                    break
    cv2.destroyAllWindows()


def main() -> int:
    """Parse options and run the Phase 7 interactive preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    args = build_parser().parse_args()
    source: SourceValue = args.video if args.video is not None else args.camera_index
    try:
        run_preview(source, width=args.width, height=args.height)
    except (LandmarkDetectionError, VideoSourceError, ValueError) as error:
        LOGGER.error("Distraction preview failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
