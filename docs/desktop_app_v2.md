# Desktop App V2

Desktop App V2 modernizes the Windows PySide6 interface while preserving the
existing camera, landmark, monitoring, risk, alert, session, and JSONL logging
components.

## Product layout

The interface uses a responsive two-column layout:

- The left side keeps the camera dominant and shows only operational indicators
  and session time.
- The right side presents the overall driver state, a stable-height alert card,
  readable observations, and session controls.
- Developer Mode opens a separate telemetry panel containing raw metrics and
  reason codes. These details do not clutter the normal interface.

The visual state always includes text and a symbol in addition to color. Internal
reason codes are translated into driver-facing descriptions, while Developer
Mode retains the original codes for diagnosis.

## Architecture preserved

```text
PySide6 V2 presentation (main thread)
        │ commands / immutable display results
        ▼
MonitoringWorker (background thread)
        │
        ├── VideoSource + MediaPipe detector
        ├── Existing feature and temporal monitors
        ├── Existing risk and alert engines
        └── SessionManager + JsonlEventLogger
```

The UI does not calculate EAR, MOR, PERCLOS, head pose, drowsiness,
distraction, risk, or alert timing. It only formats results produced by the
existing pipeline.

## Alert presentation

The fixed-height alert card prevents layout movement as alerts appear and
clear. Active alerts identify L1, L2, or L3 and display a readable observation
reason. A retained event is explicitly marked **RECENT EVENT · CLEARED**, so it
cannot be mistaken for an active risk.

## Settings entry point

The Settings button currently displays safe operational information. Thresholds
remain configuration-managed; they are not exposed as casual user controls.
Editable camera, audio, volume, and display preferences can be added after V2
visual validation.

## Launch for review

From the repository root:

```powershell
.\.venv\Scripts\python.exe -m dms.desktop.qt_app
```

The prior Windows executable is not rebuilt during this milestone. Validate the
Python-launched V2 interface first, then package it only after design approval.

## Prototype limitations

The underlying educational DMS limitations remain unchanged. Lighting,
sunglasses, occlusion, camera position, and individual variation can affect
observations. The interface does not make automotive-certified, medical,
fatigue, or intoxication determinations.
