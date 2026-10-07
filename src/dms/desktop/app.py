"""Tkinter Desktop App V1 for the existing Driver Monitoring System."""

from __future__ import annotations

import argparse
import base64
from dataclasses import dataclass
import logging
from pathlib import Path
from queue import Empty, Full, Queue
from threading import Event, Thread
import time
from typing import Callable

import cv2
import numpy as np

from dms.alerts.audio import play_warning_sound
from dms.camera.source import VideoSource, VideoSourceError
from dms.desktop.config import DEFAULT_SETTINGS_PATH, DesktopSettings, load_desktop_settings
from dms.desktop.pipeline import DmsMonitoringPipeline, PipelineResult
from dms.desktop.session import SessionInfo, SessionManager
from dms.detection.face_landmarks import LandmarkDetectionError, MediaPipeFaceLandmarkerDetector

LOGGER = logging.getLogger(__name__)
WINDOW_TITLE = "Driver Monitoring System — Desktop App V1"


@dataclass(frozen=True)
class WorkerMessage:
    """A thread-safe notification delivered from the monitoring worker to Tk."""

    kind: str
    payload: object | None = None


@dataclass(frozen=True)
class StartSessionCommand:
    """A request to begin a new session with user-entered identifiers."""

    subject_id: str
    session_id: str | None


class MonitoringWorker(Thread):
    """Run camera and DMS inference away from Tkinter's UI event loop."""

    def __init__(self, settings: DesktopSettings, messages: Queue[WorkerMessage],
                 *, alert_output: Callable[[], None] = play_warning_sound) -> None:
        super().__init__(name="dms-monitoring-worker", daemon=True)
        self._settings = settings
        self._messages = messages
        self._alert_output = alert_output
        self._commands: Queue[StartSessionCommand | str] = Queue()
        self._shutdown_requested = Event()

    def request_start(self, subject_id: str, session_id: str | None) -> None:
        """Queue a session-start request from the UI thread."""
        self._commands.put(StartSessionCommand(subject_id, session_id))

    def request_stop(self) -> None:
        """Queue a graceful session-stop request."""
        self._commands.put("stop")

    def request_shutdown(self) -> None:
        """Request resource cleanup and thread exit."""
        self._shutdown_requested.set()
        self._commands.put("shutdown")

    def run(self) -> None:
        """Wait for sessions and execute them serially until shutdown."""
        self._publish("worker_ready")
        while not self._shutdown_requested.is_set():
            try:
                command = self._commands.get(timeout=0.1)
            except Empty:
                continue
            if command == "shutdown":
                break
            if isinstance(command, StartSessionCommand):
                self._run_session(command)
        self._publish("worker_stopped")

    def _run_session(self, command: StartSessionCommand) -> None:
        manager = SessionManager(self._settings.log_directory)
        pipeline: DmsMonitoringPipeline | None = None
        source: VideoSource | None = None
        try:
            info = manager.start(subject_id=command.subject_id, session_id=command.session_id)
            self._publish("session_started", info)
            source = VideoSource(
                self._settings.camera_index,
                width=self._settings.preview_width,
                height=self._settings.preview_height,
            )
            source.open()
            pipeline = DmsMonitoringPipeline(
                MediaPipeFaceLandmarkerDetector(),
                visual_alert_hold_seconds=self._settings.visual_alert_hold_seconds,
                looking_away_persistence_seconds=self._settings.looking_away_persistence_seconds,
            )
            previous_signature: tuple[object, ...] | None = None
            started_at = time.perf_counter()
            frame_count = 0
            while not self._shutdown_requested.is_set():
                if self._stop_requested():
                    break
                frame = source.read()
                result = pipeline.process_frame(frame)
                signature = self._log_signature(result)
                if self._settings.log_every_frame or signature != previous_signature or result.decision.emit_audio:
                    manager.log(result.event)
                previous_signature = signature
                if result.decision.emit_audio:
                    self._alert_output()
                frame_count += 1
                elapsed = max(time.perf_counter() - started_at, 1e-6)
                self._publish_latest("frame", (result, frame_count / elapsed))
        except (LandmarkDetectionError, VideoSourceError, ValueError, OSError, RuntimeError) as error:
            LOGGER.exception("Desktop monitoring session failed.")
            self._publish("error", str(error))
        finally:
            if pipeline is not None:
                pipeline.close()
            if source is not None:
                source.close()
            completed = manager.stop()
            if completed is not None:
                self._publish("session_stopped", completed)

    def _stop_requested(self) -> bool:
        """Consume stop/shutdown commands between frames without blocking."""
        try:
            command = self._commands.get_nowait()
        except Empty:
            return False
        if command == "shutdown":
            self._shutdown_requested.set()
            return True
        if command == "stop":
            return True
        if isinstance(command, StartSessionCommand):
            self._publish("error", "A session is already active. Stop it before starting another.")
        return False

    @staticmethod
    def _log_signature(result: PipelineResult) -> tuple[object, ...]:
        return (
            result.eye_status.eye_state,
            result.eye_status.prolonged_eye_closure,
            result.yawn_status.mouth_state,
            result.yawn_status.sustained_yawn_observed,
            result.distraction.attention_state,
            result.drowsiness.state,
            result.assessment.risk_level,
            result.decision.level,
        )

    def _publish(self, kind: str, payload: object | None = None) -> None:
        """Publish control status without blocking worker cleanup behind frames."""
        self._publish_latest(kind, payload)

    def _publish_latest(self, kind: str, payload: object | None) -> None:
        """Keep at most two UI frames so rendering cannot grow memory usage."""
        try:
            self._messages.put_nowait(WorkerMessage(kind, payload))
        except Full:
            try:
                self._messages.get_nowait()
            except Empty:
                pass
            try:
                self._messages.put_nowait(WorkerMessage(kind, payload))
            except Full:
                pass


class DesktopApplication:
    """Main window that displays worker results without calculating DMS decisions."""

    def __init__(self, root: object, settings: DesktopSettings) -> None:
        import tkinter as tk
        from tkinter import ttk

        self._tk = tk
        self._ttk = ttk
        self._root = root
        self._settings = settings
        self._messages: Queue[WorkerMessage] = Queue(maxsize=2)
        self._worker = MonitoringWorker(settings, self._messages)
        self._session_started_monotonic: float | None = None
        self._photo: object | None = None
        self._closing = False
        self._status = {name: tk.StringVar(value="—") for name in (
            "camera", "face", "risk", "alert", "eye", "perclos", "closure", "yawns",
            "attention", "fps", "latency", "logging", "duration", "developer",
        )}
        self._subject_id = tk.StringVar()
        self._session_id = tk.StringVar()
        self._developer_mode = tk.BooleanVar(value=settings.developer_mode_default)
        self._build_window()
        self._worker.start()
        self._root.after(30, self._poll_messages)
        self._root.protocol("WM_DELETE_WINDOW", self._close)

    def _build_window(self) -> None:
        self._root.title(WINDOW_TITLE)
        self._root.minsize(930, 680)
        main = self._ttk.Frame(self._root, padding=12)
        main.grid(sticky="nsew")
        self._root.columnconfigure(0, weight=1)
        self._root.rowconfigure(0, weight=1)
        main.columnconfigure(0, weight=3)
        main.columnconfigure(1, weight=2)
        main.rowconfigure(0, weight=1)

        preview_box = self._ttk.LabelFrame(main, text="Live Camera")
        preview_box.grid(row=0, column=0, rowspan=2, sticky="nsew", padx=(0, 10))
        preview_box.rowconfigure(0, weight=1)
        preview_box.columnconfigure(0, weight=1)
        self._preview = self._ttk.Label(preview_box, text="Start a session to open the camera.", anchor="center")
        self._preview.grid(row=0, column=0, sticky="nsew", padx=8, pady=8)
        self._ttk.Label(preview_box, textvariable=self._status["camera"]).grid(row=1, column=0, sticky="w", padx=8, pady=(0, 8))

        status_box = self._ttk.LabelFrame(main, text="Monitoring Status")
        status_box.grid(row=0, column=1, sticky="new")
        for index, (label, key) in enumerate((
            ("Risk", "risk"), ("Alert", "alert"), ("Face", "face"), ("Eye", "eye"),
            ("PERCLOS", "perclos"), ("Eye closure", "closure"), ("Yawn count", "yawns"),
            ("Attention", "attention"), ("FPS", "fps"), ("Latency", "latency"),
        )):
            self._ttk.Label(status_box, text=f"{label}:").grid(row=index, column=0, sticky="w", padx=8, pady=2)
            self._ttk.Label(status_box, textvariable=self._status[key]).grid(row=index, column=1, sticky="w", padx=8, pady=2)

        controls = self._ttk.LabelFrame(main, text="Session Controls")
        controls.grid(row=1, column=1, sticky="sew", pady=(10, 0))
        controls.columnconfigure(1, weight=1)
        self._ttk.Label(controls, text="Subject ID:").grid(row=0, column=0, sticky="w", padx=8, pady=(8, 2))
        self._ttk.Entry(controls, textvariable=self._subject_id).grid(row=0, column=1, sticky="ew", padx=8, pady=(8, 2))
        self._ttk.Label(controls, text="Session ID:").grid(row=1, column=0, sticky="w", padx=8, pady=2)
        self._ttk.Entry(controls, textvariable=self._session_id).grid(row=1, column=1, sticky="ew", padx=8, pady=2)
        self._start_button = self._ttk.Button(controls, text="Start Session", command=self._start_session)
        self._start_button.grid(row=2, column=0, padx=8, pady=8, sticky="ew")
        self._stop_button = self._ttk.Button(controls, text="Stop Session", command=self._stop_session, state="disabled")
        self._stop_button.grid(row=2, column=1, padx=8, pady=8, sticky="ew")
        self._ttk.Label(controls, text="Session duration:").grid(row=3, column=0, sticky="w", padx=8, pady=2)
        self._ttk.Label(controls, textvariable=self._status["duration"]).grid(row=3, column=1, sticky="w", padx=8, pady=2)
        self._ttk.Label(controls, text="Logging:").grid(row=4, column=0, sticky="nw", padx=8, pady=(2, 8))
        self._ttk.Label(controls, textvariable=self._status["logging"], wraplength=260).grid(row=4, column=1, sticky="w", padx=8, pady=(2, 8))

        self._ttk.Checkbutton(main, text="Developer Mode", variable=self._developer_mode,
                              command=self._toggle_developer).grid(row=2, column=0, sticky="w", pady=(10, 0))
        self._developer_box = self._ttk.LabelFrame(main, text="Developer Details")
        self._ttk.Label(self._developer_box, textvariable=self._status["developer"], justify="left").pack(
            anchor="w", padx=8, pady=8
        )
        self._toggle_developer()

    def _toggle_developer(self) -> None:
        if self._developer_mode.get():
            self._developer_box.grid(row=3, column=0, columnspan=2, sticky="ew", pady=(4, 0))
        else:
            self._developer_box.grid_remove()

    def _start_session(self) -> None:
        from tkinter import messagebox

        subject_id = self._subject_id.get().strip()
        if not subject_id:
            messagebox.showerror(WINDOW_TITLE, "Enter a Subject ID before starting a session.")
            return
        self._worker.request_start(subject_id, self._session_id.get().strip() or None)
        self._start_button.configure(state="disabled")
        self._status["camera"].set("Starting camera and landmark detector…")

    def _stop_session(self) -> None:
        self._worker.request_stop()
        self._stop_button.configure(state="disabled")
        self._status["camera"].set("Stopping session and closing log…")

    def _poll_messages(self) -> None:
        try:
            while True:
                self._handle_message(self._messages.get_nowait())
        except Empty:
            pass
        if self._session_started_monotonic is not None:
            self._status["duration"].set(_format_duration(time.perf_counter() - self._session_started_monotonic))
        if not self._closing:
            self._root.after(30, self._poll_messages)

    def _handle_message(self, message: WorkerMessage) -> None:
        if message.kind == "worker_ready":
            self._status["camera"].set("Ready — no active session")
        elif message.kind == "session_started":
            info = message.payload
            assert isinstance(info, SessionInfo)
            self._session_started_monotonic = time.perf_counter()
            self._status["logging"].set(f"Active: {info.log_path}")
            self._status["camera"].set(f"Camera {self._settings.camera_index} active")
            self._stop_button.configure(state="normal")
        elif message.kind == "session_stopped":
            info = message.payload
            assert isinstance(info, SessionInfo)
            self._session_started_monotonic = None
            self._status["camera"].set("Ready — no active session")
            self._status["logging"].set(f"Saved: {info.log_path}")
            self._start_button.configure(state="normal")
            self._stop_button.configure(state="disabled")
        elif message.kind == "frame":
            result, fps = message.payload
            assert isinstance(result, PipelineResult)
            self._display_result(result, fps)
        elif message.kind == "error":
            from tkinter import messagebox

            self._session_started_monotonic = None
            self._status["camera"].set("Session failed — see message")
            self._start_button.configure(state="normal")
            self._stop_button.configure(state="disabled")
            messagebox.showerror(WINDOW_TITLE, str(message.payload))

    def _display_result(self, result: PipelineResult, fps: float) -> None:
        self._status["face"].set("Present" if result.face_detected else "Missing")
        self._status["risk"].set(result.assessment.risk_level.value.upper())
        self._status["alert"].set(f"L{int(result.decision.level)} — {result.decision.message or 'None'}")
        self._status["eye"].set(result.eye_status.eye_state.value)
        self._status["perclos"].set(_format_float(result.drowsiness.perclos))
        self._status["closure"].set(f"{result.eye_status.eye_closure_duration_seconds:.2f} s")
        self._status["yawns"].set(str(result.yawn_status.yawn_count))
        self._status["attention"].set(result.distraction.attention_state.value)
        self._status["fps"].set(f"{fps:.1f}")
        self._status["latency"].set(f"{result.inference_latency_ms:.1f} ms")
        self._status["developer"].set(_developer_text(result, fps))
        self._show_frame(result.frame_bgr)

    def _show_frame(self, frame_bgr: np.ndarray) -> None:
        rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
        height, width = rgb.shape[:2]
        scale = min(self._settings.preview_width / width, self._settings.preview_height / height, 1.0)
        if scale != 1.0:
            rgb = cv2.resize(rgb, (round(width * scale), round(height * scale)))
        ok, encoded = cv2.imencode(".ppm", rgb)
        if not ok:
            return
        self._photo = self._tk.PhotoImage(data=base64.b64encode(encoded.tobytes()).decode("ascii"), format="PPM")
        self._preview.configure(image=self._photo, text="")

    def _close(self) -> None:
        self._closing = True
        self._worker.request_shutdown()
        self._wait_for_worker_then_destroy()

    def _wait_for_worker_then_destroy(self) -> None:
        if self._worker.is_alive():
            self._root.after(50, self._wait_for_worker_then_destroy)
        else:
            self._root.destroy()


def _format_float(value: float | None) -> str:
    return "—" if value is None else f"{value:.2f}"


def _format_duration(seconds: float) -> str:
    minutes, seconds = divmod(int(seconds), 60)
    return f"{minutes:02d}:{seconds:02d}"


def _developer_text(result: PipelineResult, fps: float) -> str:
    pose = result.pose
    return "\n".join((
        f"EAR: {_format_float(result.eye_metrics.average_ear if result.eye_metrics else None)}",
        f"MOR: {_format_float(result.mouth_metrics.opening_ratio if result.mouth_metrics else None)}",
        f"PERCLOS: {_format_float(result.drowsiness.perclos)} | coverage: {result.drowsiness.coverage:.2f}",
        f"Eye closure: {result.eye_status.eye_closure_duration_seconds:.2f}s | yawns: {result.yawn_status.yawn_count}",
        f"Yaw/Pitch/Roll: {pose.yaw_degrees:+.1f}/{pose.pitch_degrees:+.1f}/{pose.roll_degrees:+.1f}°"
        if pose else "Yaw/Pitch/Roll: unavailable",
        f"Away: {result.distraction.looking_away_duration_seconds:.2f}s | state: {result.distraction.attention_state.value}",
        f"Risk: {result.assessment.risk_level.value} | reasons: {', '.join(result.assessment.reasons) or 'none'}",
        f"Alert level: {int(result.decision.level)} | FPS: {fps:.1f} | latency: {result.inference_latency_ms:.1f}ms",
    ))


def main() -> int:
    """Retain the original module entry point while delegating to the Qt UI."""
    from dms.desktop.qt_app import main as qt_main

    return qt_main()


if __name__ == "__main__":
    raise SystemExit(main())
