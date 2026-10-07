"""PySide6 presentation layer for Driver Monitoring System Desktop App V2."""

from __future__ import annotations

import argparse
import logging
from pathlib import Path
from queue import Empty, Queue
import time

import cv2
from PySide6.QtCore import QTimer, Qt
from PySide6.QtGui import QCloseEvent, QImage
from PySide6.QtWidgets import (
    QApplication, QFormLayout, QFrame, QGridLayout, QHBoxLayout, QLabel,
    QLineEdit, QMainWindow, QMessageBox, QPushButton, QScrollArea, QSizePolicy,
    QSplitter, QVBoxLayout, QWidget,
)

from dms.alerts.manager import AlertLevel
from dms.alerts.presentation import AlertDisplayState
from dms.desktop.app import MonitoringWorker, WorkerMessage
from dms.desktop.config import DEFAULT_SETTINGS_PATH, DesktopSettings, load_desktop_settings
from dms.desktop.pipeline import PipelineResult
from dms.desktop.presentation import (
    StatePresentation, format_attention, present_alert, present_state,
)
from dms.desktop.session import SessionInfo
from dms.desktop.theme import APP_STYLE
from dms.desktop.widgets import (
    AlertCard, CameraPreview, IndicatorPill, MetricTile, ObservationRow,
    SettingsDialog, StateCard,
)
from dms.monitoring.risk_engine import RiskLevel

LOGGER = logging.getLogger(__name__)
WINDOW_TITLE = "Driver Monitoring System — Desktop App V2"


class DesktopWindow(QMainWindow):
    """Render background-worker results without calculating DMS decisions."""

    def __init__(self, settings: DesktopSettings) -> None:
        super().__init__()
        self._settings = settings
        self._messages: Queue[WorkerMessage] = Queue(maxsize=2)
        self._worker = MonitoringWorker(settings, self._messages)
        self._session_started_monotonic: float | None = None
        self._current_log_path: Path | None = None
        self._closing = False
        self._observations: dict[str, ObservationRow] = {}
        self._metrics: dict[str, MetricTile] = {}
        self.setWindowTitle(WINDOW_TITLE)
        self.setMinimumSize(1000, 650)
        self.resize(1280, 800)
        self._build_ui()
        self._timer = QTimer(self)
        self._timer.timeout.connect(self._poll_messages)
        self._timer.start(30)
        self._worker.start()

    def _build_ui(self) -> None:
        root = QWidget()
        root.setObjectName("AppRoot")
        self.setCentralWidget(root)
        layout = QVBoxLayout(root)
        layout.setContentsMargins(18, 14, 18, 16)
        layout.setSpacing(12)
        layout.addWidget(self._build_header())

        splitter = QSplitter(Qt.Orientation.Horizontal)
        splitter.setChildrenCollapsible(False)
        splitter.setHandleWidth(8)
        splitter.addWidget(self._build_camera_panel())
        splitter.addWidget(self._build_status_panel())
        splitter.setStretchFactor(0, 3)
        splitter.setStretchFactor(1, 2)
        splitter.setSizes([790, 450])
        layout.addWidget(splitter, 1)

        self._developer_panel = self._build_developer_panel()
        layout.addWidget(self._developer_panel)
        self._toggle_developer(self._settings.developer_mode_default)

        self._state_card.set_presentation(
            StatePresentation("READY", "Start monitoring when the driver is prepared", "—", "normal")
        )
        empty_alert = AlertDisplayState(AlertLevel.NONE, "", False, False)
        self._alert_card.set_presentation(
            present_alert(
                risk_level=RiskLevel.NORMAL, reasons=(), level=AlertLevel.NONE,
                show_visual=False, retained=empty_alert,
            )
        )

    def _build_header(self) -> QWidget:
        header = QFrame()
        header.setObjectName("TopBar")
        layout = QHBoxLayout(header)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(12)
        mark = QLabel("DMS")
        mark.setObjectName("BrandMark")
        mark.setAlignment(Qt.AlignmentFlag.AlignCenter)
        layout.addWidget(mark)
        titles = QVBoxLayout()
        titles.setSpacing(0)
        title = QLabel("Driver Monitoring System")
        title.setObjectName("AppTitle")
        subtitle = QLabel("REAL-TIME SAFETY OBSERVATION  ·  DESKTOP V2")
        subtitle.setObjectName("AppSubtitle")
        titles.addWidget(title)
        titles.addWidget(subtitle)
        layout.addLayout(titles)
        layout.addStretch(1)
        self._developer_button = QPushButton("Developer Mode")
        self._developer_button.setObjectName("DeveloperButton")
        self._developer_button.setCheckable(True)
        self._developer_button.setChecked(self._settings.developer_mode_default)
        self._developer_button.toggled.connect(self._toggle_developer)
        self._developer_button.setToolTip("Show or hide technical monitoring telemetry")
        layout.addWidget(self._developer_button)
        settings_button = QPushButton("Settings")
        settings_button.clicked.connect(self._open_settings)
        layout.addWidget(settings_button)
        return header

    def _build_camera_panel(self) -> QWidget:
        panel = _card()
        panel.setMinimumWidth(570)
        layout = QVBoxLayout(panel)
        layout.setContentsMargins(14, 12, 14, 13)
        layout.setSpacing(10)
        heading = QHBoxLayout()
        section = QLabel("LIVE CAMERA")
        section.setProperty("role", "section")
        heading.addWidget(section)
        heading.addStretch(1)
        self._camera_indicator = IndicatorPill("CAMERA READY")
        heading.addWidget(self._camera_indicator)
        layout.addLayout(heading)
        self._preview = CameraPreview()
        layout.addWidget(self._preview, 1)
        footer = QHBoxLayout()
        footer.setSpacing(12)
        self._monitoring_indicator = IndicatorPill("MONITORING INACTIVE")
        self._logging_indicator = IndicatorPill("LOGGING INACTIVE")
        footer.addWidget(self._monitoring_indicator)
        footer.addWidget(self._logging_indicator)
        footer.addStretch(1)
        duration_text = QLabel("SESSION")
        duration_text.setProperty("role", "caption")
        self._duration_value = QLabel("00:00")
        self._duration_value.setObjectName("DurationValue")
        footer.addWidget(duration_text, 0, Qt.AlignmentFlag.AlignVCenter)
        footer.addWidget(self._duration_value, 0, Qt.AlignmentFlag.AlignVCenter)
        layout.addLayout(footer)
        return panel

    def _build_status_panel(self) -> QWidget:
        scroll = QScrollArea()
        scroll.setObjectName("StatusScroll")
        scroll.setWidgetResizable(True)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        content = QWidget()
        content.setObjectName("StatusContent")
        content.setMinimumWidth(365)
        layout = QVBoxLayout(content)
        layout.setContentsMargins(0, 0, 4, 0)
        layout.setSpacing(10)
        self._state_card = StateCard()
        self._alert_card = AlertCard()
        layout.addWidget(self._state_card)
        layout.addWidget(self._alert_card)
        layout.addWidget(self._build_observations_card())
        layout.addWidget(self._build_session_card())
        layout.addStretch(1)
        scroll.setWidget(content)
        return scroll

    def _build_observations_card(self) -> QWidget:
        card = _card()
        layout = QVBoxLayout(card)
        layout.setContentsMargins(13, 12, 13, 13)
        layout.setSpacing(7)
        title = QLabel("DRIVER OBSERVATIONS")
        title.setProperty("role", "section")
        layout.addWidget(title)
        for key, name in (
            ("eyes", "Eyes"),
            ("perclos", "PERCLOS"),
            ("yawns", "Yawns"),
            ("attention", "Attention"),
            ("face", "Face"),
        ):
            row = ObservationRow(name)
            self._observations[key] = row
            layout.addWidget(row)
        return card

    def _build_session_card(self) -> QWidget:
        card = _card()
        layout = QVBoxLayout(card)
        layout.setContentsMargins(15, 13, 15, 15)
        layout.setSpacing(10)
        title = QLabel("SESSION CONTROL")
        title.setProperty("role", "section")
        subtitle = QLabel("Create a consented monitoring session and structured log.")
        subtitle.setProperty("role", "muted")
        subtitle.setWordWrap(True)
        layout.addWidget(title)
        layout.addWidget(subtitle)
        form = QFormLayout()
        form.setContentsMargins(0, 4, 0, 0)
        form.setHorizontalSpacing(10)
        form.setVerticalSpacing(9)
        self._subject_id = QLineEdit()
        self._subject_id.setPlaceholderText("Required · e.g. Driver_01")
        self._session_id = QLineEdit()
        self._session_id.setPlaceholderText("Optional · generated automatically")
        form.addRow("Subject ID", self._subject_id)
        form.addRow("Session ID", self._session_id)
        layout.addLayout(form)
        buttons = QHBoxLayout()
        buttons.setSpacing(8)
        self._start_button = QPushButton("START MONITORING")
        self._start_button.setObjectName("PrimaryButton")
        self._start_button.clicked.connect(self._start_session)
        self._stop_button = QPushButton("STOP")
        self._stop_button.setObjectName("StopButton")
        self._stop_button.clicked.connect(self._stop_session)
        self._stop_button.setEnabled(False)
        buttons.addWidget(self._start_button, 2)
        buttons.addWidget(self._stop_button, 1)
        layout.addLayout(buttons)
        status_row = QHBoxLayout()
        status_row.setSpacing(7)
        self._session_monitoring = IndicatorPill("MONITORING INACTIVE")
        self._session_logging = IndicatorPill("LOGGING INACTIVE")
        status_row.addWidget(self._session_monitoring)
        status_row.addWidget(self._session_logging)
        status_row.addStretch(1)
        layout.addLayout(status_row)
        self._session_summary = QLabel("No active session")
        self._session_summary.setProperty("role", "caption")
        self._session_summary.setWordWrap(True)
        self._log_summary = QLabel("Logs will be saved when monitoring starts.")
        self._log_summary.setProperty("role", "caption")
        self._log_summary.setWordWrap(True)
        self._log_summary.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        layout.addWidget(self._session_summary)
        layout.addWidget(self._log_summary)
        return card

    def _build_developer_panel(self) -> QWidget:
        panel = QFrame()
        panel.setObjectName("DeveloperPanel")
        layout = QVBoxLayout(panel)
        layout.setContentsMargins(12, 9, 12, 11)
        layout.setSpacing(7)
        heading = QHBoxLayout()
        title = QLabel("DEVELOPER TELEMETRY")
        title.setProperty("role", "section")
        hint = QLabel("Raw diagnostics · not driver-facing conclusions")
        hint.setProperty("role", "caption")
        heading.addWidget(title)
        heading.addStretch(1)
        heading.addWidget(hint)
        layout.addLayout(heading)
        grid = QGridLayout()
        grid.setContentsMargins(0, 0, 0, 0)
        grid.setHorizontalSpacing(7)
        grid.setVerticalSpacing(6)
        names = (
            ("ear", "EAR"), ("mor", "MOR"), ("perclos", "PERCLOS"),
            ("closure", "Eye closure"), ("yawns", "Yawn info"),
            ("pose", "Yaw / Pitch / Roll"), ("away", "Looking away"),
            ("coverage", "Coverage"), ("fps", "FPS"), ("latency", "Latency"),
            ("risk", "Risk state"), ("reasons", "Reason codes"),
            ("alert", "Alert output"), ("logging", "Logging"),
        )
        for index, (key, label) in enumerate(names):
            tile = MetricTile(label)
            self._metrics[key] = tile
            grid.addWidget(tile, index // 5, index % 5)
        for column in range(5):
            grid.setColumnStretch(column, 1)
        layout.addLayout(grid)
        return panel

    def _toggle_developer(self, visible: bool) -> None:
        self._developer_panel.setVisible(visible)
        self._developer_button.setText("Developer Mode · ON" if visible else "Developer Mode")

    def _open_settings(self) -> None:
        SettingsDialog(self._settings, self).exec()

    def _start_session(self) -> None:
        subject_id = self._subject_id.text().strip()
        if not subject_id:
            QMessageBox.critical(self, WINDOW_TITLE, "Enter a Subject ID before starting monitoring.")
            self._subject_id.setFocus()
            return
        self._worker.request_start(subject_id, self._session_id.text().strip() or None)
        self._set_inputs_enabled(False)
        self._start_button.setEnabled(False)
        self._stop_button.setEnabled(False)
        self._camera_indicator.setText("CAMERA STARTING")
        self._camera_indicator.set_tone("warning")
        self._preview.show_state("STARTING CAMERA", "Initializing camera and facial landmarks…")
        self._session_summary.setText("Starting monitoring session…")

    def _stop_session(self) -> None:
        self._worker.request_stop()
        self._stop_button.setEnabled(False)
        self._camera_indicator.setText("CAMERA STOPPING")
        self._camera_indicator.set_tone("warning")
        self._session_summary.setText("Stopping session and finalizing log…")

    def _poll_messages(self) -> None:
        try:
            while True:
                self._handle_message(self._messages.get_nowait())
        except Empty:
            pass
        if self._session_started_monotonic is not None:
            duration = _format_duration(time.perf_counter() - self._session_started_monotonic)
            self._duration_value.setText(duration)

    def _handle_message(self, message: WorkerMessage) -> None:
        if message.kind == "worker_ready":
            self._camera_indicator.setText("CAMERA READY")
            self._camera_indicator.set_tone("idle")
        elif message.kind == "session_started":
            self._handle_session_started(message.payload)
        elif message.kind == "session_stopped":
            self._handle_session_stopped(message.payload)
        elif message.kind == "frame":
            result, fps = message.payload
            assert isinstance(result, PipelineResult)
            self._display_result(result, fps)
        elif message.kind == "error":
            self._handle_error(str(message.payload))

    def _handle_session_started(self, payload: object | None) -> None:
        assert isinstance(payload, SessionInfo)
        self._session_started_monotonic = time.perf_counter()
        self._current_log_path = payload.log_path
        self._duration_value.setText("00:00")
        self._camera_indicator.setText(f"CAMERA {self._settings.camera_index} ACTIVE")
        self._camera_indicator.set_tone("active")
        self._set_monitoring_indicators(active=True)
        self._session_summary.setText(f"Session · {payload.session_id}")
        self._log_summary.setText(f"Logging to {payload.log_path}")
        self._log_summary.setToolTip(str(payload.log_path))
        self._metrics["logging"].set_value("ACTIVE", tooltip=str(payload.log_path))
        self._stop_button.setEnabled(True)

    def _handle_session_stopped(self, payload: object | None) -> None:
        assert isinstance(payload, SessionInfo)
        self._session_started_monotonic = None
        self._current_log_path = payload.log_path
        self._camera_indicator.setText("CAMERA READY")
        self._camera_indicator.set_tone("idle")
        self._set_monitoring_indicators(active=False)
        self._preview.show_state("CAMERA STANDBY", "Start monitoring to begin")
        self._session_summary.setText(f"Completed · {payload.session_id}")
        self._log_summary.setText(f"Log saved to {payload.log_path}")
        self._log_summary.setToolTip(str(payload.log_path))
        self._metrics["logging"].set_value("SAVED", tooltip=str(payload.log_path))
        self._state_card.set_presentation(
            StatePresentation("READY", "Previous session completed safely", "—", "normal")
        )
        self._start_button.setEnabled(True)
        self._stop_button.setEnabled(False)
        self._set_inputs_enabled(True)

    def _handle_error(self, message: str) -> None:
        self._session_started_monotonic = None
        self._camera_indicator.setText("CAMERA ERROR")
        self._camera_indicator.set_tone("critical")
        self._set_monitoring_indicators(active=False)
        self._preview.show_state("CAMERA UNAVAILABLE", "Review the error message and try again")
        self._session_summary.setText("Monitoring could not continue")
        self._start_button.setEnabled(True)
        self._stop_button.setEnabled(False)
        self._set_inputs_enabled(True)
        QMessageBox.critical(self, WINDOW_TITLE, message)

    def _display_result(self, result: PipelineResult, fps: float) -> None:
        self._state_card.set_presentation(present_state(result.assessment.risk_level))
        self._alert_card.set_presentation(
            present_alert(
                risk_level=result.assessment.risk_level,
                reasons=result.assessment.reasons,
                level=result.decision.level,
                show_visual=result.decision.show_visual,
                retained=result.display_alert,
            )
        )
        eye_value = result.eye_status.eye_state.value.replace("_", " ").upper()
        self._observations["eyes"].set_observation(
            eye_value, f"Current closure · {result.eye_status.eye_closure_duration_seconds:.2f} s"
        )
        perclos = result.drowsiness.perclos
        self._observations["perclos"].set_observation(
            _format_percent(perclos), f"Window coverage · {result.drowsiness.coverage:.0%}"
        )
        self._observations["yawns"].set_observation(
            str(result.yawn_status.yawn_count),
            f"Mouth state · {result.yawn_status.mouth_state.value.replace('_', ' ')}",
        )
        self._observations["attention"].set_observation(
            format_attention(result.distraction.attention_state.value),
            f"Away duration · {result.distraction.looking_away_duration_seconds:.2f} s",
        )
        self._observations["face"].set_observation(
            "DETECTED" if result.face_detected else "NOT DETECTED",
            "Landmark tracking available" if result.face_detected else "Camera cannot see the driver",
        )
        self._update_developer_metrics(result, fps)
        self._show_frame(result.frame_bgr)

    def _update_developer_metrics(self, result: PipelineResult, fps: float) -> None:
        pose = result.pose
        pose_text = (
            f"{pose.yaw_degrees:+.1f}° / {pose.pitch_degrees:+.1f}° / {pose.roll_degrees:+.1f}°"
            if pose else "Unavailable"
        )
        reasons = ", ".join(result.assessment.reasons) or "none"
        log_state = "ACTIVE" if self._session_started_monotonic is not None else "INACTIVE"
        values = {
            "ear": _format_float(result.eye_metrics.average_ear if result.eye_metrics else None),
            "mor": _format_float(result.mouth_metrics.opening_ratio if result.mouth_metrics else None),
            "perclos": _format_float(result.drowsiness.perclos),
            "closure": f"{result.eye_status.eye_closure_duration_seconds:.2f} s",
            "yawns": f"{result.yawn_status.yawn_count} · {result.yawn_status.mouth_state.value}",
            "pose": pose_text,
            "away": f"{result.distraction.looking_away_duration_seconds:.2f} s",
            "coverage": f"{result.drowsiness.coverage:.2f}",
            "fps": f"{fps:.1f}",
            "latency": f"{result.inference_latency_ms:.1f} ms",
            "risk": result.assessment.risk_level.value,
            "reasons": reasons,
            "alert": f"L{int(result.decision.level)} · audio={result.decision.emit_audio}",
            "logging": log_state,
        }
        for key, value in values.items():
            tooltip = str(self._current_log_path) if key == "logging" and self._current_log_path else value
            self._metrics[key].set_value(value, tooltip=tooltip)

    def _show_frame(self, frame_bgr: object) -> None:
        rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
        height, width, _ = rgb.shape
        image = QImage(
            rgb.data, width, height, rgb.strides[0], QImage.Format.Format_RGB888
        ).copy()
        self._preview.set_image(image)

    def _set_monitoring_indicators(self, *, active: bool) -> None:
        monitoring_text = "MONITORING ACTIVE" if active else "MONITORING INACTIVE"
        logging_text = "LOGGING ACTIVE" if active else "LOGGING INACTIVE"
        tone = "active" if active else "idle"
        for indicator in (self._monitoring_indicator, self._session_monitoring):
            indicator.setText(monitoring_text)
            indicator.set_tone(tone)
        for indicator in (self._logging_indicator, self._session_logging):
            indicator.setText(logging_text)
            indicator.set_tone(tone)

    def _set_inputs_enabled(self, enabled: bool) -> None:
        self._subject_id.setEnabled(enabled)
        self._session_id.setEnabled(enabled)

    def closeEvent(self, event: QCloseEvent) -> None:  # noqa: N802 - Qt callback name
        self._closing = True
        self._timer.stop()
        self._worker.request_shutdown()
        self._worker.join(timeout=3.0)
        if self._worker.is_alive():
            LOGGER.warning("Monitoring worker did not stop within the shutdown timeout.")
        event.accept()


def _card() -> QFrame:
    card = QFrame()
    card.setProperty("card", True)
    card.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Preferred)
    return card


def _format_float(value: float | None) -> str:
    return "—" if value is None else f"{value:.2f}"


def _format_percent(value: float | None) -> str:
    return "CALIBRATING" if value is None else f"{value:.0%}"


def _format_duration(seconds: float) -> str:
    total_seconds = int(seconds)
    hours, remainder = divmod(total_seconds, 3600)
    minutes, seconds = divmod(remainder, 60)
    return f"{hours:02d}:{minutes:02d}:{seconds:02d}" if hours else f"{minutes:02d}:{seconds:02d}"


def main() -> int:
    """Launch Desktop App V2 while retaining all existing CLI previews."""
    parser = argparse.ArgumentParser(description="Launch the DMS Desktop App V2.")
    parser.add_argument(
        "--config", type=Path, default=DEFAULT_SETTINGS_PATH,
        help="Path to the desktop JSON configuration file.",
    )
    parser.add_argument("--smoke-test", action="store_true", help=argparse.SUPPRESS)
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")
    try:
        settings = load_desktop_settings(args.config)
    except ValueError as error:
        LOGGER.error("Desktop app startup failed: %s", error)
        return 1
    application = QApplication([])
    application.setApplicationName("Driver Monitoring System")
    application.setStyle("Fusion")
    application.setStyleSheet(APP_STYLE)
    window = DesktopWindow(settings)
    window.show()
    if args.smoke_test:
        QTimer.singleShot(350, window.close)
    return application.exec()


if __name__ == "__main__":
    raise SystemExit(main())
