"""PySide6 Desktop App V1 presentation layer for the existing DMS."""

from __future__ import annotations

import argparse
import logging
from pathlib import Path
from queue import Empty, Queue
import time

import cv2
from PySide6.QtCore import QTimer, Qt
from PySide6.QtGui import QCloseEvent, QImage, QPixmap
from PySide6.QtWidgets import (
    QApplication, QCheckBox, QFormLayout, QFrame, QGridLayout, QGroupBox,
    QHBoxLayout, QLabel, QLineEdit, QMainWindow, QMessageBox, QPushButton,
    QSizePolicy, QVBoxLayout, QWidget,
)

from dms.desktop.app import MonitoringWorker, WorkerMessage
from dms.alerts.presentation import AlertDisplayState
from dms.desktop.config import DEFAULT_SETTINGS_PATH, DesktopSettings, load_desktop_settings
from dms.desktop.pipeline import PipelineResult
from dms.desktop.session import SessionInfo

LOGGER = logging.getLogger(__name__)
WINDOW_TITLE = "Driver Monitoring System — Desktop App V1"


class DesktopWindow(QMainWindow):
    """Render monitoring-worker output without calculating DMS decisions."""

    def __init__(self, settings: DesktopSettings) -> None:
        super().__init__()
        self._settings = settings
        self._messages: Queue[WorkerMessage] = Queue(maxsize=2)
        self._worker = MonitoringWorker(settings, self._messages)
        self._session_started_monotonic: float | None = None
        self._closing = False
        self._status: dict[str, QLabel] = {}
        self.setWindowTitle(WINDOW_TITLE)
        self.setMinimumSize(930, 680)
        self._build_ui()
        self._timer = QTimer(self)
        self._timer.timeout.connect(self._poll_messages)
        self._timer.start(30)
        self._worker.start()

    def _build_ui(self) -> None:
        central = QWidget()
        self.setCentralWidget(central)
        layout = QGridLayout(central)
        layout.setContentsMargins(12, 12, 12, 12)
        layout.setColumnStretch(0, 3)
        layout.setColumnStretch(1, 2)

        camera_group = QGroupBox("Live Camera")
        camera_layout = QVBoxLayout(camera_group)
        self._preview = QLabel("Start a session to open the camera.")
        self._preview.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self._preview.setMinimumSize(self._settings.preview_width, self._settings.preview_height)
        self._preview.setFrameShape(QFrame.Shape.StyledPanel)
        camera_layout.addWidget(self._preview, 1)
        self._add_status(camera_layout, "camera", "Camera: Ready — no active session")
        layout.addWidget(camera_group, 0, 0, 2, 1)

        status_group = QGroupBox("Monitoring Status")
        status_layout = QVBoxLayout(status_group)
        self._alert_banner = QLabel("NO ACTIVE ALERT")
        self._alert_banner.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self._alert_banner.setWordWrap(True)
        self._alert_banner.setFixedHeight(82)
        self._alert_banner.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed)
        status_layout.addWidget(self._alert_banner)
        status_form = QFormLayout()
        status_layout.addLayout(status_form)
        for label, key in (
            ("Risk", "risk"), ("Alert", "alert"), ("Face", "face"), ("Eye", "eye"),
            ("PERCLOS", "perclos"), ("Eye closure", "closure"), ("Yawn count", "yawns"),
            ("Attention", "attention"), ("Recent cleared event", "recent_alert"),
            ("FPS", "fps"), ("Latency", "latency"),
        ):
            value = QLabel("—")
            if key == "recent_alert":
                value.setFixedHeight(24)
                value.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed)
            self._status[key] = value
            status_form.addRow(f"{label}:", value)
        layout.addWidget(status_group, 0, 1)

        session_group = QGroupBox("Session Controls")
        session_layout = QFormLayout(session_group)
        self._subject_id = QLineEdit()
        self._subject_id.setPlaceholderText("Required, e.g. driver_01")
        self._session_id = QLineEdit()
        self._session_id.setPlaceholderText("Optional — generated automatically")
        session_layout.addRow("Subject ID:", self._subject_id)
        session_layout.addRow("Session ID:", self._session_id)
        buttons = QHBoxLayout()
        self._start_button = QPushButton("Start Session")
        self._start_button.clicked.connect(self._start_session)
        self._stop_button = QPushButton("Stop Session")
        self._stop_button.clicked.connect(self._stop_session)
        self._stop_button.setEnabled(False)
        buttons.addWidget(self._start_button)
        buttons.addWidget(self._stop_button)
        session_layout.addRow(buttons)
        self._add_status(session_layout, "duration", "Session duration: —")
        self._add_status(session_layout, "logging", "Logging: inactive", wrap=True)
        layout.addWidget(session_group, 1, 1)

        self._developer_mode = QCheckBox("Developer Mode")
        self._developer_mode.setChecked(self._settings.developer_mode_default)
        self._developer_mode.toggled.connect(self._toggle_developer)
        layout.addWidget(self._developer_mode, 2, 0, 1, 2)
        self._developer_group = QGroupBox("Developer Details")
        details_layout = QVBoxLayout(self._developer_group)
        self._status["developer"] = QLabel("No frame received yet.")
        self._status["developer"].setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        details_layout.addWidget(self._status["developer"])
        layout.addWidget(self._developer_group, 3, 0, 1, 2)
        self._toggle_developer(self._developer_mode.isChecked())
        self._set_alert_display(None)

    def _add_status(self, layout: QVBoxLayout | QFormLayout, key: str, text: str,
                    *, wrap: bool = False) -> None:
        value = QLabel(text)
        value.setWordWrap(wrap)
        self._status[key] = value
        layout.addWidget(value)

    def _toggle_developer(self, visible: bool) -> None:
        self._developer_group.setVisible(visible)

    def _start_session(self) -> None:
        subject_id = self._subject_id.text().strip()
        if not subject_id:
            QMessageBox.critical(self, WINDOW_TITLE, "Enter a Subject ID before starting a session.")
            return
        self._worker.request_start(subject_id, self._session_id.text().strip() or None)
        self._start_button.setEnabled(False)
        self._status["camera"].setText("Camera: starting camera and landmark detector…")

    def _stop_session(self) -> None:
        self._worker.request_stop()
        self._stop_button.setEnabled(False)
        self._status["camera"].setText("Camera: stopping session and closing log…")

    def _poll_messages(self) -> None:
        try:
            while True:
                self._handle_message(self._messages.get_nowait())
        except Empty:
            pass
        if self._session_started_monotonic is not None:
            self._status["duration"].setText(
                f"Session duration: {_format_duration(time.perf_counter() - self._session_started_monotonic)}"
            )

    def _handle_message(self, message: WorkerMessage) -> None:
        if message.kind == "session_started":
            info = message.payload
            assert isinstance(info, SessionInfo)
            self._session_started_monotonic = time.perf_counter()
            self._status["camera"].setText(f"Camera: {self._settings.camera_index} active")
            self._status["logging"].setText(f"Logging: active — {info.log_path}")
            self._stop_button.setEnabled(True)
        elif message.kind == "session_stopped":
            info = message.payload
            assert isinstance(info, SessionInfo)
            self._session_started_monotonic = None
            self._status["camera"].setText("Camera: ready — no active session")
            self._status["logging"].setText(f"Logging: saved — {info.log_path}")
            self._start_button.setEnabled(True)
            self._stop_button.setEnabled(False)
        elif message.kind == "frame":
            result, fps = message.payload
            assert isinstance(result, PipelineResult)
            self._display_result(result, fps)
        elif message.kind == "error":
            self._session_started_monotonic = None
            self._status["camera"].setText("Camera: session failed")
            self._start_button.setEnabled(True)
            self._stop_button.setEnabled(False)
            QMessageBox.critical(self, WINDOW_TITLE, str(message.payload))

    def _display_result(self, result: PipelineResult, fps: float) -> None:
        self._status["face"].setText("Present" if result.face_detected else "Missing")
        self._status["risk"].setText(result.assessment.risk_level.value.upper())
        self._status["alert"].setText(
            f"L{int(result.decision.level)} — {result.decision.message or 'None'}"
        )
        live_alert = AlertDisplayState(
            level=result.decision.level,
            message=result.decision.message,
            visible=result.decision.show_visual,
            is_held=False,
        )
        self._set_alert_display(live_alert)
        if result.display_alert.is_held:
            recent_text = f"Cleared: L{int(result.display_alert.level)} — {result.display_alert.message}"
            self._status["recent_alert"].setText(recent_text)
            self._status["recent_alert"].setToolTip(recent_text)
            self._status["recent_alert"].setStyleSheet("color: #666666;")
        else:
            self._status["recent_alert"].setText("None")
            self._status["recent_alert"].setToolTip("")
            self._status["recent_alert"].setStyleSheet("")
        self._status["eye"].setText(result.eye_status.eye_state.value)
        self._status["perclos"].setText(_format_float(result.drowsiness.perclos))
        self._status["closure"].setText(f"{result.eye_status.eye_closure_duration_seconds:.2f} s")
        self._status["yawns"].setText(str(result.yawn_status.yawn_count))
        self._status["attention"].setText(result.distraction.attention_state.value)
        self._status["fps"].setText(f"{fps:.1f}")
        self._status["latency"].setText(f"{result.inference_latency_ms:.1f} ms")
        self._status["developer"].setText(_developer_text(result, fps))
        self._show_frame(result.frame_bgr)

    def _set_alert_display(self, alert: AlertDisplayState | None) -> None:
        """Render the pipeline-provided alert presentation state prominently."""
        if alert is None or not alert.visible:
            self._alert_banner.setText("NO ACTIVE ALERT")
            self._alert_banner.setStyleSheet(
                "background: #d9ead3; color: #274e13; font-size: 16px; font-weight: 700; padding: 8px;"
            )
            return
        label = f"ALERT L{int(alert.level)}\n{alert.message}"
        colors = {
            1: ("#ffd966", "#3d3200"),
            2: ("#f6b26b", "#4a2100"),
            3: ("#cc0000", "#ffffff"),
        }
        background, foreground = colors.get(int(alert.level), ("#ffd966", "#3d3200"))
        self._alert_banner.setText(label)
        self._alert_banner.setStyleSheet(
            f"background: {background}; color: {foreground}; font-size: 16px; "
            "font-weight: 700; padding: 8px;"
        )

    def _show_frame(self, frame_bgr: object) -> None:
        rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
        height, width, _ = rgb.shape
        image = QImage(rgb.data, width, height, rgb.strides[0], QImage.Format.Format_RGB888).copy()
        pixmap = QPixmap.fromImage(image).scaled(
            self._settings.preview_width, self._settings.preview_height,
            Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation,
        )
        self._preview.setPixmap(pixmap)
        self._preview.setText("")

    def closeEvent(self, event: QCloseEvent) -> None:  # noqa: N802 - Qt callback name
        self._closing = True
        self._timer.stop()
        self._worker.request_shutdown()
        self._worker.join(timeout=2.0)
        event.accept()


def _format_float(value: float | None) -> str:
    return "—" if value is None else f"{value:.2f}"


def _format_duration(seconds: float) -> str:
    minutes, seconds = divmod(int(seconds), 60)
    return f"{minutes:02d}:{seconds:02d}"


def _developer_text(result: PipelineResult, fps: float) -> str:
    pose = result.pose
    pose_text = (f"{pose.yaw_degrees:+.1f}/{pose.pitch_degrees:+.1f}/{pose.roll_degrees:+.1f}°"
                 if pose else "unavailable")
    return "\n".join((
        f"EAR: {_format_float(result.eye_metrics.average_ear if result.eye_metrics else None)} | "
        f"MOR: {_format_float(result.mouth_metrics.opening_ratio if result.mouth_metrics else None)}",
        f"PERCLOS: {_format_float(result.drowsiness.perclos)} | coverage: {result.drowsiness.coverage:.2f}",
        f"Eye closure: {result.eye_status.eye_closure_duration_seconds:.2f}s | yawns: {result.yawn_status.yawn_count}",
        f"Yaw/Pitch/Roll: {pose_text} | away: {result.distraction.looking_away_duration_seconds:.2f}s",
        f"Risk: {result.assessment.risk_level.value} | reasons: {', '.join(result.assessment.reasons) or 'none'}",
        f"Live alert: L{int(result.decision.level)} | recent cleared: "
        f"{'L' + str(int(result.display_alert.level)) if result.display_alert.is_held else 'none'} | FPS: {fps:.1f} | "
        f"latency: {result.inference_latency_ms:.1f}ms",
    ))


def main() -> int:
    """Launch the desktop application while retaining all CLI previews."""
    parser = argparse.ArgumentParser(description="Launch the DMS Desktop App V1.")
    parser.add_argument("--config", type=Path, default=DEFAULT_SETTINGS_PATH,
                        help="Path to the desktop JSON configuration file.")
    parser.add_argument("--smoke-test", action="store_true", help=argparse.SUPPRESS)
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    try:
        settings = load_desktop_settings(args.config)
    except ValueError as error:
        LOGGER.error("Desktop app startup failed: %s", error)
        return 1
    application = QApplication([])
    window = DesktopWindow(settings)
    window.show()
    if args.smoke_test:
        QTimer.singleShot(250, window.close)
    return application.exec()


if __name__ == "__main__":
    raise SystemExit(main())
