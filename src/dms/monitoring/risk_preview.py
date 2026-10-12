"""Interactive Phase 8 preview of combined prototype risk observations."""

from __future__ import annotations

import argparse
import logging
import time
from pathlib import Path

import cv2
import numpy as np

from dms.camera.source import SourceValue, VideoSource, VideoSourceError
from dms.detection.face_landmarks import LandmarkDetectionError, MediaPipeFaceLandmarkerDetector
from dms.features.eye_analysis import EyeClosureTracker, measure_eyes
from dms.features.head_pose import HeadPoseError, estimate_head_pose
from dms.features.mouth_analysis import YawnTracker, measure_mouth
from dms.monitoring.distraction import DistractionTracker
from dms.monitoring.drowsiness import DrowsinessMonitor
from dms.monitoring.risk_engine import RiskAssessment, RiskEngine, RiskLevel

LOGGER = logging.getLogger(__name__)
WINDOW_NAME = "DMS Phase 8 - Risk Observations"


def build_parser() -> argparse.ArgumentParser:
    """Create command-line options for the combined risk preview."""
    parser = argparse.ArgumentParser(description="Preview combined prototype risk observations.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--camera-index", type=int, help="Open this camera index, usually 0.")
    group.add_argument("--video", type=Path, help="Open this video file.")
    parser.add_argument("--width", type=int, help="Requested camera frame width.")
    parser.add_argument("--height", type=int, help="Requested camera frame height.")
    return parser


def _draw_status(frame: np.ndarray, assessment: RiskAssessment, *, fps: float, latency_ms: float) -> None:
    """Draw current rule outcome and evidence; this preview emits no alert."""
    colors = {
        RiskLevel.NORMAL: (0, 255, 0),
        RiskLevel.MONITORING_LIMITED: (0, 255, 255),
        RiskLevel.DISTRACTED: (0, 165, 255),
        RiskLevel.DROWSY: (0, 165, 255),
        RiskLevel.HIGH_RISK: (0, 0, 255),
        RiskLevel.FACE_NOT_DETECTED: (0, 0, 255),
    }
    cv2.putText(frame, f"RISK: {assessment.risk_level.value.upper()}", (16, 32),
                cv2.FONT_HERSHEY_SIMPLEX, 0.75, colors[assessment.risk_level], 2, cv2.LINE_AA)
    reasons = ", ".join(assessment.reasons) if assessment.reasons else "no active observation"
    cv2.putText(frame, f"Reasons: {reasons}", (16, 60), cv2.FONT_HERSHEY_SIMPLEX,
                0.55, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, "Alerts are not enabled in Phase 8", (16, 88), cv2.FONT_HERSHEY_SIMPLEX,
                0.55, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, f"FPS: {fps:.1f} | Landmark latency: {latency_ms:.1f} ms", (16, 116),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)


def run_preview(source: SourceValue, *, width: int | None = None, height: int | None = None) -> None:
    """Show combined risk observations until q or Escape is pressed."""
    eye_tracker = EyeClosureTracker()
    yawn_tracker = YawnTracker()
    drowsiness_monitor = DrowsinessMonitor()
    distraction_tracker = DistractionTracker()
    risk_engine = RiskEngine()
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
                face = faces[0] if faces else None
                eye_metrics = measure_eyes(face, frame.shape) if face else None
                mouth_metrics = measure_mouth(face, frame.shape) if face else None
                pose = None
                if face:
                    try:
                        pose = estimate_head_pose(face, frame.shape)
                    except HeadPoseError:
                        LOGGER.debug("Head pose unavailable for this frame.")
                eye_status = eye_tracker.update(
                    eye_metrics.bilateral_closure_ear if eye_metrics else None,
                    now,
                )
                yawn_status = yawn_tracker.update(mouth_metrics.opening_ratio if mouth_metrics else None, now)
                drowsiness = drowsiness_monitor.update(eye_status, now)
                distraction = distraction_tracker.update(face_detected=face is not None, pose=pose,
                                                         timestamp_seconds=now)
                assessment = risk_engine.evaluate(drowsiness=drowsiness, distraction=distraction,
                                                  yawn=yawn_status)
                frame_count += 1
                _draw_status(frame, assessment, fps=frame_count / max(now - started_at, 1e-6),
                             latency_ms=latency_ms)
                cv2.imshow(WINDOW_NAME, frame)
                if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                    break
    cv2.destroyAllWindows()


def main() -> int:
    """Parse options and run the Phase 8 interactive preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    args = build_parser().parse_args()
    source: SourceValue = args.video if args.video is not None else args.camera_index
    try:
        run_preview(source, width=args.width, height=args.height)
    except (LandmarkDetectionError, VideoSourceError, ValueError) as error:
        LOGGER.error("Risk preview failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
