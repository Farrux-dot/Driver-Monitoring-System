# AI-Based Driver Monitoring System

An educational computer-vision prototype for observing driver-facing video and flagging safety-relevant behavior over time. It is not an automotive-certified safety system and must not be used as the sole basis for driving decisions.

## Android status

Android Milestone 1 provides a verified Kotlin and Jetpack Compose toolchain.
Milestone 2 adds the pure Kotlin `android/dms-core` module plus versioned shared
behavior, landmark, logging, and golden time-series contracts under `shared/`.
Milestone 3 adds a lifecycle-bound CameraX front-camera preview, runtime camera
permission handling, latest-frame analysis plumbing, and capture/analyzed FPS
diagnostics. Milestone 4 adds pinned on-device MediaPipe Face Landmarker
inference and a 478-point diagnostic overlay. Analysis coordinates remain
upright and unmirrored, while a shared CameraX ViewPort and output transform
align the rendered dots with the mirrored preview. Milestone 5 adds pure Kotlin
EAR and MOR geometry with shared Desktop/Android numerical parity fixtures and
live on-device diagnostics. Milestone 6 adds monotonic-time eye closure, blink,
rolling PERCLOS, and sustained mouth-opening/yawn observations. Missing
landmarks are marked unknown and excluded from observable PERCLOS time.
Milestone 7 adds OpenCV `solvePnP` head pose with canonical yaw, pitch, and roll,
plus duration-qualified looking-away and face-absence observations. Milestone 8
adds explainable risk precedence, reason codes, rate-limited alert escalation,
retained visual warnings, and Android audio/vibration output. Milestone 9 adds
manual, optional research-session recording with pseudonymous subject IDs,
automatically generated session IDs, canonical JSONL observations, safe stop,
consecutive sessions, elapsed-time status, and Storage Access Framework export.
Monitoring and alerts continue whether recording is active or stopped.
Milestone 10 adds a responsive automotive-inspired Compose UI with simplified
Driver Mode, detailed Developer Mode, independent monitoring controls, a
fixed-height alert surface, and integrated recording/export controls. Android
`0.7.1` corrected EAR/MOR distances for
portrait pixel aspect and fixed the MediaPipe anatomical left/right eye labels.
Android `0.7.2` separates current prolonged closure from rolling PERCLOS
history: confirmed reopening clears active L3 output after one second without
erasing the valid 60-second PERCLOS measurement. Android `0.7.3` limits the
historical-only `DROWSY` risk display to a configurable two seconds before
returning current risk to `NORMAL`. Android `0.8.0` implements Milestone 9
without recording raw video, audio, or facial-landmark coordinate arrays.
Android `0.9.0` implements the Milestone 10 UI without changing validated DMS
thresholds, temporal behavior, risk precedence, or alert policy.
Android `0.9.1` hardens repeated-blink handling by requiring bilateral
low-EAR evidence for closure, keeps PERCLOS-only history separate from current
acute closure, and formalizes independent monitoring/recording lifecycle
states with truthful STOPPED/STARTING/ACTIVE/ERROR presentation.
Android `0.10.0` implements Milestone 11 lifecycle and permission safety:
foreground-only camera processing, rotation-safe controller recreation,
interruption-aware recording finalization, permission/error recovery, resource
release, duplicate-start protection, and interrupted JSONL-tail recovery.
Android `0.11.0` implements Milestone 12 performance instrumentation: live and
structured capture/analyzed FPS, inference, processing and capture-to-decision
latency, estimated backpressure skips, process memory/CPU, battery, and thermal
diagnostics plus a reproducible physical-device probe procedure. Validated DMS
feature, temporal, risk, and alert behavior is unchanged.
See
`docs/android_toolchain.md`,
`docs/android_contracts.md`, `docs/android_camerax.md`, and
`docs/android_landmarks.md`, plus `docs/android_feature_metrics.md` and
`docs/android_temporal_monitoring.md`, and
`docs/android_head_pose_distraction.md`, `docs/android_risk_alerts.md`, and
`docs/android_eye_state_diagnostic.md`, plus
`docs/android_drowsiness_recovery.md`, `docs/android_session_recording.md`, and
`docs/android_ui_v1.md`, `docs/android_lifecycle_permissions.md`, and
`docs/android_performance_validation.md`. The initial Samsung SM-A336B
measurement report is in
`docs/android_performance_results_sm_a336b_2026-10-12.md`.

Open the `android` directory in Android Studio to run the Android app. The first
launch requests camera permission; frames remain on the device and are neither
stored nor uploaded. Derived numerical observations are written only after the
user explicitly selects **Start Recording**.

## Current status

The prototype observes eye closure, blinks, PERCLOS, yawning-like mouth opening, head pose and face absence, and combines these observations into risk states and alerts. It runs on Windows desktop and Android. Detection accuracy has not yet been measured on a labelled dataset. It does not detect impairment or medical conditions and is not a safety-certified system.

## Planned architecture

```text
src/dms/
├── camera/       # Camera and video-file sources
├── detection/    # Face and landmark detectors (Phase 2)
├── features/     # Eye, mouth, pose, and gaze measurements
├── monitoring/   # Temporal state and risk decisions
├── alerts/       # Alert policies and output adapters
└── utils/        # Shared timing, logging, and configuration helpers

configs/          # Versioned, documented runtime settings
data/             # Ignored raw/processed datasets; tracked placeholders only
docs/             # Design notes and limitations
models/           # Model metadata; learned weights are ignored
notebooks/        # Exploration, kept separate from production code
tests/            # Hardware-independent unit tests
```

## Setup

Use Python 3.10–3.12. From PowerShell in the repository root:

```powershell
py -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install --upgrade pip
python -m pip install --upgrade setuptools
python -m pip install -r requirements.txt
python -m pip install -e .
```

If PowerShell blocks activation, run `Set-ExecutionPolicy -Scope Process RemoteSigned` for the current session, or invoke `.venv\Scripts\python.exe` directly.

## Run the video preview

With a local camera:

```powershell
python -m dms.camera.preview --camera-index 0
```

With a video file:

```powershell
python -m dms.camera.preview --video path\to\driver_video.mp4
```

Press **q** or **Esc** in the preview window to exit. `--no-display` checks that a source can deliver frames without opening a window:

```powershell
python -m dms.camera.preview --camera-index 0 --no-display --max-frames 30
```

## Run face-landmark debugging (Phase 2)

After installing the updated requirements, show the detected facial landmarks:

```powershell
python -m dms.detection.download_model
python -m dms.detection.landmark_preview --camera-index 0
```

Landmarks are diagnostic output, not driver-state decisions. If no face is found,
the preview displays `FACE NOT DETECTED`; temporary loss is expected under
occlusion, poor lighting, or when the driver turns away.

## Run eye-analysis debugging (Phase 3)

The Phase 3 preview displays EAR for both eyes, closure duration, and blink
count. It reports measurements only; it does not diagnose drowsiness.

```powershell
python -m dms.features.eye_preview --camera-index 0
```

See `docs/eye_detection.md` for the EAR formula, initial thresholds, and their
calibration limitations.

## Run temporal eye-closure observations (Phase 4)

This preview calculates a time-weighted rolling PERCLOS value and an explainable
prototype score. It is an observation aid, not a diagnosis or safety-certified decision.

```powershell
python -m dms.monitoring.drowsiness_preview --camera-index 0
```

See `docs/drowsiness_observation.md` for its data-quality guard and calibration limits.

## Run mouth and yawn observations (Phase 5)

This preview shows normalized mouth opening, open-mouth duration, and sustained
mouth-opening observations. It does not prove yawning, fatigue, or impairment.

```powershell
python -m dms.features.yawn_preview --camera-index 0
```

See `docs/yawn_detection.md` for the mouth-opening ratio and limitations.

## Run head-pose debugging (Phase 6)

This preview estimates yaw, pitch, and roll from facial-landmark geometry. The
forward-range label is not a gaze or attention decision.

```powershell
python -m dms.features.head_pose_preview --camera-index 0
```

See `docs/head_pose.md` for the method and camera-calibration limitations.

## Run distraction observations (Phase 7)

This preview reports only sustained head orientation outside the forward range
and sustained face absence. It intentionally does not estimate eye gaze or emit alerts.

```powershell
python -m dms.monitoring.distraction_preview --camera-index 0
```

See `docs/distraction_observation.md` for the temporal guard and limitations.

## Run combined risk observations (Phase 8)

This preview combines the temporal drowsiness, mouth-opening, and distraction
observations with documented rule precedence. It displays no alert.

```powershell
python -m dms.monitoring.risk_preview --camera-index 0
```

See `docs/risk_engine.md` for the exact prototype rules and limitations.

## Run alert preview (Phase 9)

This preview adds visual warnings and rate-limited Windows notification sounds
to the Phase 8 risk observations. It is a prototype output, not a safety-certified alert.

```powershell
python -m dms.alerts.alert_preview --camera-index 0
```

See `docs/alerts.md` for the escalation and cooldown policy.

For an on-screen manual timing investigation, add `--trace-timing` to log each
raw condition, persistence start, risk transition, and alert emission. See
`docs/alert_timing.md` for the trace fields.

## Log monitoring events (Phase 10)

Write important state transitions and audio-alert emissions as structured JSONL:

```powershell
python -m dms.alerts.alert_preview --camera-index 0 --event-log logs\monitoring_events.jsonl
```

For an explicitly consented data-collection session, `--log-every-frame` records
the full derived feature stream for later labeling and evaluation:

```powershell
python -m dms.alerts.alert_preview --camera-index 0 --event-log logs\monitoring_events.jsonl --log-every-frame
```

The log contains derived observations only, not video frames or identity data.
See `docs/event_logging.md` for the schema, privacy limits, and safe collection guidance.

## Run Desktop App V2

Desktop App V2 provides a modern PySide6 interface for starting/stopping
sessions, viewing the live camera and readable driver state, and writing one
structured log per session. The camera and DMS inference continue to run in a
background worker, and all command-line previews remain available for debugging.

Double-click `launch_desktop_app.bat`, or run:

```powershell
.\.venv\Scripts\python.exe -m dms.desktop.qt_app
```

Enter a Subject ID, optionally enter a Session ID, then select **Start
Monitoring**. Developer Mode reveals raw telemetry without cluttering the normal
interface. See `docs/desktop_app_v2.md` for design, architecture, and limitations.

## Build the Windows executable

The last packaged executable represents the approved V1 interface. After V2
visual review and approval, it can be rebuilt as a one-folder Windows executable:

```powershell
.\.venv\Scripts\python.exe -m PyInstaller --noconfirm --clean dms_desktop.spec
```

Launch `dist\DriverMonitoringSystem\DriverMonitoringSystem.exe`. Keep the
complete output folder together. See `docs/windows_executable.md` for details.

## Test

```powershell
python -m pytest
```

## Safety and limitations

This prototype will be sensitive to lighting, camera placement, sunglasses, occlusions, image quality, head movement, and individual variation. Alerts will be based on sustained observable behavior, not isolated frames. A camera can observe visual cues only; it cannot prove intoxication, fatigue, or a medical condition. Alcohol detection requires appropriate additional sensors/data.
