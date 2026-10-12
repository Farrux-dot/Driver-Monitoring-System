# Android Milestone 9: Manual session recording

Android `0.8.0` adds explicit, optional research-data recording. Driver
monitoring, risk decisions, visual warnings, audio, and vibration remain active
when no session is being recorded and continue after a session is stopped.

## User workflow

1. Enter a pseudonymous Subject ID such as `Driver_01`.
2. Select **Start Recording**. A UTC-based Session ID is generated
   automatically.
3. Confirm the red recording indicator and elapsed duration.
4. Select **Stop Recording**. The pending observation queue is drained and the
   JSONL writer is flushed and closed.
5. Select a saved log with **Newer** / **Older**, then select **Export Selected
   Log** and choose a destination through Android's system document picker.

Multiple sessions can be recorded without restarting the camera or app. A
duplicate Start request is rejected. If two sessions begin within the same UTC
second, `_2`, `_3`, and subsequent suffixes preserve unique IDs and files.

## Architecture

```text
CameraX + MediaPipe + temporal/risk/alert pipeline
                    |
                    +--> live Compose status and alerts
                    |
                    +--> optional immutable observation snapshot
                              |
                       dedicated writer executor
                              |
                      canonical JSONL session file
                              |
                       user-requested SAF export
```

Camera analysis only creates and enqueues a derived snapshot. JSON encoding,
file writes, flushing, closing, and export run on a dedicated single-threaded
writer. A recording/storage failure stops that recording and reports an error;
it does not stop camera analysis or alerts.

## File location and lifecycle

Private working files are stored below the app-specific external Documents
directory in `dms_sessions/`. This location requires no broad storage
permission. Android may remove app-specific files when the app is uninstalled,
so important sessions should be exported before uninstalling or clearing app
data.

Each file is append-only JSON Lines:

- line 1: one `session_start` record;
- subsequent lines: canonical `observation` records;
- each line is an independently parseable JSON object;
- the writer flushes at least once per second and always flushes/closes on a
  normal Stop action.

Completed files remain selectable and exportable after an app restart. Export
uses Android's Storage Access Framework, so the user controls the destination
and the app does not request general storage access.

## Contract compatibility

Records use:

- `shared/contracts/dms-session-start-v1.schema.json`;
- `shared/contracts/dms-observation-v1.schema.json`;
- schema version `1.0.0`;
- configuration version `desktop_rules_1.0.0`;
- ISO 8601 UTC timestamps ending in `Z`;
- monotonic session/frame elapsed milliseconds;
- the same enums, units, feature definitions, risk states, and reason codes as
  Desktop-compatible shared contracts.

Blink and yawn counters are rebased to zero for each recording session without
resetting the live temporal monitors. Rolling PERCLOS is intentionally not
reset: it remains a truthful rolling monitoring measurement and may contain
valid observations from immediately before recording began.

`event_type` is `frame` for ordinary samples, `state_change` when monitored
state changes, and `alert_event` for new visual/audio/persistent alert events.
Rule-engine outputs are prototype predictions and are not ML ground-truth
labels.

## Privacy and data scope

The default recorder saves numerical features, validity flags, temporal state,
head pose, risk/alert output, and performance measurements. It does not save:

- camera images or video;
- microphone audio;
- face crops;
- facial-landmark coordinate arrays;
- a driver's name or biometric identity.

Subject IDs are pseudonymous research identifiers. Users should not enter a
person's real name.

## Known limitations

- CameraX's `KEEP_ONLY_LATEST` analyzer does not expose the number of frames it
  discards, so `dropped_or_skipped_frames` is currently recorded as zero and
  documented as unavailable instrumentation rather than an observed count.
- Unexpected process termination can prevent the final flush, although prior
  newline-complete JSONL records remain recoverable.
- This is an educational prototype, not an automotive-certified safety or
  medical system.
