# Android Milestone 11: lifecycle and permissions

Android `0.10.0` makes the DMS camera, inference, alert, and optional recording
lifecycles explicit. It does not add a foreground service and does not run the
camera continuously in the background.

## Supported lifecycle policy

| Event | Camera and inference | Recording | Resume behavior |
|---|---|---|---|
| App launch with permission | Starts in `STARTING`, then `ACTIVE` | Remains idle | Automatic |
| Home, screen lock, or true background | CameraX, analyzer, MediaPipe, audio, and vibration are released | Active JSONL session is finalized | Monitoring restarts when the foreground returns; recording does not restart |
| Screen rotation/configuration change | Old controller is released and a new controller is created | Same active session remains open | Automatic, without a duplicate session |
| Camera permission denied/revoked | `ERROR`; no camera processing | Active session is finalized | Starts only after permission is available again and monitoring was previously requested |
| Camera unavailable/interrupted | `ERROR`; controller and alerts close | Active session is finalized | User presses Start Monitoring to retry |
| Manual Stop Recording | No effect on monitoring | Current session is finalized | Monitoring remains active |
| Manual Stop Monitoring | Camera and alerts close after required session finalization | Active session is finalized first | Remains stopped until the user starts it |
| Activity/process destruction | Normal lifecycle stop requests finalization | Writer flushes/closes; an abruptly truncated final JSONL record is repaired on next launch | No background camera |

`STOPPED`, `STARTING`, `ACTIVE`, and `ERROR` come from one lifecycle
coordinator. Recording callbacks cannot start or stop the camera independently;
they only complete a pending lifecycle transition when finalization was
explicitly requested.

## Permission behavior

The app requests `android.permission.CAMERA` at runtime. A denial presents
`MONITORING ERROR` and a retry action. When Android no longer allows the normal
permission dialog, the UI directs the user to the app's system settings.
Permission is checked again whenever the Activity returns to the foreground,
so revocation outside the app cannot leave a stale ACTIVE state.

Camera permission loss does not erase or restart a research session. The active
session is finalized exactly once and appears among saved sessions.

## Resource and interruption safety

- `CameraPreviewController.start()` is idempotent.
- Activity pause cancels active tone and vibration immediately.
- Activity stop closes CameraX analysis, unbinds its use cases, removes camera
  observers, closes MediaPipe, releases alert output, and shuts down the
  analysis executor.
- CameraX camera-state errors are converted to the visible `ERROR` state rather
  than crashing the process.
- A generation key ensures a closed controller is not accidentally reused when
  the foreground returns.
- Rotation keeps the retained ViewModel and recording controller, while the old
  Activity-bound camera controller is discarded.

## JSONL interruption recovery

Session headers and observations are flushed periodically. Cleanly finalized
files end with a newline. On the next app launch, any JSONL file with an
interrupted final record is repaired conservatively:

- a complete JSON object missing only its newline is preserved and terminated;
- an incomplete final JSON fragment is truncated;
- all earlier flushed records remain unchanged.

This handles unexpected process death without inventing observations or
silently starting a replacement session.

## Android platform restrictions

This release supports visible, foreground monitoring only. Android may suspend
or terminate ordinary applications after they leave the foreground. Continuous
background camera access would require a separate, user-visible foreground
service design, additional permissions and policy review; it is intentionally
not implemented for this educational prototype.

## Known limitations

- A force-stop can prevent normal callbacks; at most the currently unflushed
  interval or incomplete final JSONL line may be lost.
- Camera availability errors differ by device vendor. The generic CameraX
  error path is handled, but broader multi-device interruption testing remains
  necessary.
- Permission-dialog appearance and permanent-denial rules vary across Android
  versions and vendor software.
- This lifecycle policy is not an automotive-certified safety guarantee.

## Physical-device validation

Android `0.10.0` (`versionCode 14`) was installed on Samsung SM-A336B running
Android 16. The following checks completed successfully:

- Launch reached `MONITORING ACTIVE` with no warning.
- Pressing Home during recording finalized exactly one new JSONL file, released
  Camera 1, and resumed monitoring without restarting recording.
- Screen lock released Camera 1; wake/unlock returned to ACTIVE.
- Landscape and portrait Activity recreation preserved the same active session
  ID and did not create a duplicate file.
- A user-fixed camera denial displayed `MONITORING ERROR` and **Open app
  settings**; restoring permission returned the app to ACTIVE.
- Two repeated Stop/Start cycles released and reacquired the camera without a
  stale alert.
- The directly invoked AndroidJUnitRunner suite passed 5/5 physical-device
  tests for alerts, vibration/audio availability, recording, and head pose.

Samsung's Camera Privacy/AppOps controls did not force an already-open CameraX
stream to report a device error during this run. The generic CameraX `ERROR`
transition and recording-finalization behavior are therefore covered by
automated state-machine tests, while additional vendor/device interruption
testing remains necessary.
