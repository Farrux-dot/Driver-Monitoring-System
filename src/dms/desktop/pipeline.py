"""GUI-independent adapter that runs existing DMS components for one frame."""

from __future__ import annotations

from dataclasses import dataclass
import logging
import time
from typing import Protocol

import numpy as np

from dms.alerts.manager import AlertDecision, AlertManager
from dms.alerts.presentation import AlertDisplayState, VisualAlertLatch
from dms.detection.face_landmarks import DetectedFace
from dms.features.eye_analysis import EyeClosureStatus, EyeMetrics, EyeClosureTracker, measure_eyes
from dms.features.head_pose import HeadPose, HeadPoseError, estimate_head_pose
from dms.features.mouth_analysis import MouthMetrics, YawnStatus, YawnTracker, measure_mouth
from dms.monitoring.distraction import DistractionObservation, DistractionTracker
from dms.monitoring.drowsiness import DrowsinessMonitor, DrowsinessObservation
from dms.monitoring.risk_engine import RiskAssessment, RiskEngine
from dms.utils.event_logging import MonitoringEvent, build_monitoring_event

LOGGER = logging.getLogger(__name__)


class FaceDetector(Protocol):
    """The small detector interface needed by the desktop pipeline."""

    def detect(self, frame_bgr: np.ndarray) -> tuple[DetectedFace, ...]: ...

    def close(self) -> None: ...


@dataclass(frozen=True)
class PipelineResult:
    """One frame's derived results for UI display and session logging."""

    frame_bgr: np.ndarray
    face_detected: bool
    eye_metrics: EyeMetrics | None
    mouth_metrics: MouthMetrics | None
    pose: HeadPose | None
    eye_status: EyeClosureStatus
    yawn_status: YawnStatus
    drowsiness: DrowsinessObservation
    distraction: DistractionObservation
    assessment: RiskAssessment
    decision: AlertDecision
    display_alert: AlertDisplayState
    inference_latency_ms: float
    event: MonitoringEvent


class DmsMonitoringPipeline:
    """Compose existing detection, monitoring, risk, and alert components."""

    def __init__(self, detector: FaceDetector, *, visual_alert_hold_seconds: float = 2.0,
                 looking_away_persistence_seconds: float = 5.0) -> None:
        self._detector = detector
        self._eye_tracker = EyeClosureTracker()
        self._yawn_tracker = YawnTracker()
        self._drowsiness_monitor = DrowsinessMonitor()
        self._distraction_tracker = DistractionTracker(
            brief_glance_grace_seconds=looking_away_persistence_seconds
        )
        self._risk_engine = RiskEngine()
        self._alert_manager = AlertManager()
        self._visual_alert_latch = VisualAlertLatch(hold_seconds=visual_alert_hold_seconds)

    def process_frame(self, frame_bgr: np.ndarray, *, timestamp_seconds: float | None = None) -> PipelineResult:
        """Process one camera frame with the unchanged DMS decision pipeline."""
        now = timestamp_seconds if timestamp_seconds is not None else time.perf_counter()
        inference_started = time.perf_counter()
        faces = self._detector.detect(frame_bgr)
        latency_ms = (time.perf_counter() - inference_started) * 1_000
        face = faces[0] if faces else None
        eye_metrics = measure_eyes(face, frame_bgr.shape) if face else None
        mouth_metrics = measure_mouth(face, frame_bgr.shape) if face else None
        pose = self._estimate_pose(face, frame_bgr.shape) if face else None
        eye_status = self._eye_tracker.update(
            eye_metrics.bilateral_closure_ear if eye_metrics else None,
            now,
        )
        yawn_status = self._yawn_tracker.update(mouth_metrics.opening_ratio if mouth_metrics else None, now)
        drowsiness = self._drowsiness_monitor.update(eye_status, now)
        distraction = self._distraction_tracker.update(
            face_detected=face is not None, pose=pose, timestamp_seconds=now
        )
        assessment = self._risk_engine.evaluate(
            drowsiness=drowsiness, distraction=distraction, yawn=yawn_status
        )
        decision = self._alert_manager.update(assessment, now)
        display_alert = self._visual_alert_latch.update(decision, now)
        event = build_monitoring_event(
            event_type="frame",
            eye_status=eye_status,
            yawn_status=yawn_status,
            distraction=distraction,
            drowsiness=drowsiness,
            assessment=assessment,
            decision=decision,
        )
        return PipelineResult(
            frame_bgr=frame_bgr,
            face_detected=face is not None,
            eye_metrics=eye_metrics,
            mouth_metrics=mouth_metrics,
            pose=pose,
            eye_status=eye_status,
            yawn_status=yawn_status,
            drowsiness=drowsiness,
            distraction=distraction,
            assessment=assessment,
            decision=decision,
            display_alert=display_alert,
            inference_latency_ms=latency_ms,
            event=event,
        )

    def close(self) -> None:
        """Release detection resources after a session ends."""
        self._detector.close()

    @staticmethod
    def _estimate_pose(face: DetectedFace, frame_shape: tuple[int, ...]) -> HeadPose | None:
        try:
            return estimate_head_pose(face, frame_shape)
        except HeadPoseError:
            LOGGER.debug("Head pose unavailable for this frame.")
            return None
