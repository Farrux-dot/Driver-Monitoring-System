# Desktop App V1

Desktop App V1 is a Windows PySide6 (Qt) shell around the existing DMS pipeline. It
does not move computer-vision, monitoring, risk, logging, or alert decisions
into the user interface.

## Architecture

```text
Qt UI (main thread)
        │ commands / latest display results
        ▼
Monitoring worker (background thread)
        │
        ├── VideoSource + MediaPipe detector
        ├── Existing eye, mouth, pose, drowsiness, distraction, risk, and alert components
        ├── SessionManager
        └── JsonlEventLogger
```

The worker owns the camera and detector. Qt only requests start/stop,
displays immutable results, and never calculates a driver-state decision. This
keeps the window responsive while inference runs.

## Sessions and logs

Enter a subject ID and optional session ID. A blank session ID is generated from
the subject ID plus the UTC start time. Each session gets its own JSONL file in
`logs/`, containing `subject_id`, `session_id`, and `session_started_at` in
every event. Duplicate session IDs receive a numeric suffix rather than
appending a new session to an old log.

The default config records every derived frame for consented dataset collection.
Change `logging.log_every_frame` in `configs/desktop_app.json` to `false` to
record only important state transitions and audio requests.

## Visual alert retention

The colored alert banner and active-alert field return to normal immediately
when the live risk clears. To keep a short event readable without making it look
active, a separate neutral `Recent cleared event` field displays it for two
seconds. This does not prolong the risk state, replay audio, or change detection
thresholds. Change `alerts.visual_hold_seconds` in `configs/desktop_app.json` to
adjust only that neutral recent-event period.

Head orientation must remain outside the forward range for five seconds before
the desktop reports `LOOKING_AWAY`. The duration is configured with
`monitoring.looking_away_persistence_seconds`; face absence retains its separate
two-second threshold.

## Launch

Double-click `launch_desktop_app.bat` in Windows Explorer, or run:

```powershell
.\.venv\Scripts\python.exe -m dms.desktop.qt_app
```

Press **Start Session** to acquire the camera and create a session log. Press
**Stop Session** before closing the app when possible; closing the window also
requests a safe worker shutdown and releases resources.

## Limitations

Qt V1 is intentionally functional rather than final visual design. It has
not been packaged as a standalone `.exe`, and physical camera behavior must be
validated on the target computer. The DMS remains an educational prototype, not
an automotive-certified safety system.
