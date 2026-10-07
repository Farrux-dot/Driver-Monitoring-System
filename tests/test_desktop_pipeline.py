"""Tests that the desktop adapter uses existing DMS decision components."""

import numpy as np

from dms.desktop.pipeline import DmsMonitoringPipeline
from dms.monitoring.risk_engine import RiskLevel


class _NoFaceDetector:
    def __init__(self) -> None:
        self.closed = False

    def detect(self, _frame: np.ndarray) -> tuple[()]:
        return ()

    def close(self) -> None:
        self.closed = True


def test_pipeline_reports_sustained_face_absence_and_releases_detector() -> None:
    detector = _NoFaceDetector()
    pipeline = DmsMonitoringPipeline(detector)
    frame = np.zeros((20, 20, 3), dtype=np.uint8)

    first = pipeline.process_frame(frame, timestamp_seconds=0.0)
    sustained = pipeline.process_frame(frame, timestamp_seconds=2.1)
    pipeline.close()

    assert first.face_detected is False
    assert sustained.assessment.risk_level is RiskLevel.FACE_NOT_DETECTED
    assert sustained.event.risk_level == "face_not_detected"
    assert detector.closed is True
