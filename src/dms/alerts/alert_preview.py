"""Interactive Phase 9 preview with rate-limited visual and audio alerts."""

from __future__ import annotations

import argparse
from contextlib import nullcontext
import logging
import time
from pathlib import Path

import cv2
import numpy as np

from dms.alerts.audio import play_warning_sound
from dms.alerts.manager import AlertDecision, AlertLevel, AlertManager
from dms.camera.source import SourceValue, VideoSource, VideoSourceError
from dms.detection.face_landmarks import LandmarkDetectionError, MediaPipeFaceLandmarkerDetector
from dms.features.eye_analysis import EyeClosureTracker, measure_eyes
from dms.features.head_pose import HeadPoseError, estimate_head_pose
from dms.features.mouth_analysis import YawnTracker, measure_mouth
from dms.monitoring.distraction import DistractionTracker
from dms.monitoring.drowsiness import DrowsinessMonitor
from dms.monitoring.risk_engine import RiskEngine
from dms.utils.event_logging import JsonlEventLogger, build_monitoring_event
from dms.utils.timing_trace import PipelineTimingTracer

LOGGER = logging.getLogger(__name__)
WINDOW_NAME = "DMS Phase 9 - Alert Preview"


def build_parser() -> argparse.ArgumentParser:
    """Create command-line options for the alert preview."""
    parser = argparse.ArgumentParser(description="Preview rate-limited DMS alerts.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--camera-index", type=int, help="Open this camera index, usually 0.")
    group.add_argument("--video", type=Path, help="Open this video file.")
    parser.add_argument("--width", type=int, help="Requested camera frame width.")
    parser.add_argument("--height", type=int, help="Requested camera frame height.")
    parser.add_argument("--trace-timing", action="store_true",
                        help="Log raw-condition, timer, risk, and alert timestamps to the console.")
    parser.add_argument("--event-log", type=Path,
                        help="Append structured JSONL monitoring events to this path.")
    parser.add_argument("--log-every-frame", action="store_true",
                        help="With --event-log, write derived observations for every frame.")
    return parser


def _draw_alert(frame: np.ndarray, decision: AlertDecision, *, fps: float, latency_ms: float) -> None:
    """Draw the current alert level and retain a clear no-alert state."""
    colors = {
        AlertLevel.NONE: (0, 255, 0),
        AlertLevel.VISUAL: (0, 255, 255),
        AlertLevel.AUDIO: (0, 165, 255),
        AlertLevel.PERSISTENT: (0, 0, 255),
    }
    label = "NO ALERT" if decision.level is AlertLevel.NONE else f"ALERT L{int(decision.level)}"
    cv2.putText(frame, label, (16, 32), cv2.FONT_HERSHEY_SIMPLEX, 0.8,
                colors[decision.level], 2, cv2.LINE_AA)
    if decision.message:
        cv2.putText(frame, decision.message, (16, 60), cv2.FONT_HERSHEY_SIMPLEX,
                    0.5, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(frame, f"FPS: {fps:.1f} | Landmark latency: {latency_ms:.1f} ms", (16, 88),
                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 2, cv2.LINE_AA)


def run_preview(source: SourceValue, *, width: int | None = None, height: int | None = None,
                trace_timing: bool = False, event_logger: JsonlEventLogger | None = None,
                log_every_frame: bool = False) -> None:
    """Show combined observations and rate-limited alert outputs until q/Escape."""
    eye_tracker = EyeClosureTracker()
    yawn_tracker = YawnTracker()
    drowsiness_monitor = DrowsinessMonitor()
    distraction_tracker = DistractionTracker()
    risk_engine = RiskEngine()
    alert_manager = AlertManager()
    timing_tracer = PipelineTimingTracer() if trace_timing else None
    previous_log_signature: tuple[object, ...] | None = None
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
                decision = alert_manager.update(assessment, now)
                if timing_tracer is not None:
                    for event in timing_tracer.observe(
                        timestamp_seconds=now,
                        eye_status=eye_status,
                        distraction=distraction,
                        assessment=assessment,
                        decision=decision,
                    ):
                        LOGGER.info("TIMING stage=%s condition=%s t=%.3fs elapsed=%.3fs",
                                    event.stage, event.condition, event.timestamp_seconds,
                                    event.elapsed_seconds)
                if decision.emit_audio:
                    play_warning_sound()
                log_signature = (
                    eye_status.eye_state,
                    eye_status.prolonged_eye_closure,
                    yawn_status.mouth_state,
                    yawn_status.sustained_yawn_observed,
                    distraction.attention_state,
                    drowsiness.state,
                    assessment.risk_level,
                    decision.level,
                )
                state_changed = log_signature != previous_log_signature
                if event_logger is not None and (log_every_frame or state_changed or decision.emit_audio):
                    event_type = "audio_alert" if decision.emit_audio else (
                        "state_change" if state_changed else "frame"
                    )
                    event_logger.log(build_monitoring_event(
                        event_type=event_type,
                        eye_status=eye_status,
                        yawn_status=yawn_status,
                        distraction=distraction,
                        drowsiness=drowsiness,
                        assessment=assessment,
                        decision=decision,
                    ))
                previous_log_signature = log_signature
                frame_count += 1
                _draw_alert(frame, decision, fps=frame_count / max(now - started_at, 1e-6),
                            latency_ms=latency_ms)
                cv2.imshow(WINDOW_NAME, frame)
                if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                    break
    cv2.destroyAllWindows()


def main() -> int:
    """Parse options and run the Phase 9 alert preview."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    args = build_parser().parse_args()
    if args.log_every_frame and args.event_log is None:
        build_parser().error("--log-every-frame requires --event-log.")
    source: SourceValue = args.video if args.video is not None else args.camera_index
    try:
        logger_context = (JsonlEventLogger.open(args.event_log) if args.event_log is not None
                          else nullcontext(None))
        with logger_context as event_logger:
            run_preview(source, width=args.width, height=args.height, trace_timing=args.trace_timing,
                        event_logger=event_logger, log_every_frame=args.log_every_frame)
    except (LandmarkDetectionError, VideoSourceError, ValueError, OSError) as error:
        LOGGER.error("Alert preview failed: %s", error)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
