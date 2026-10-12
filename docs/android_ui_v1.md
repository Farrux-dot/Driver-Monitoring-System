# Android Milestone 10: Jetpack Compose UI V1

Android `0.9.1` wraps the validated on-device DMS pipeline in a responsive
Compose interface and includes the targeted repeated-blink and lifecycle
corrections documented below. Head pose, alert timings, and the JSONL schema
remain unchanged.

## Screens and controls

**Driver Mode** emphasizes current risk, active warning, camera/monitoring
status, face presence, eye state, attention, PERCLOS, yawn count, and alert
level. The warning area keeps a stable minimum height so a new or retained
warning does not make the rest of the layout jump.

**Developer Mode** adds landmarks and numerical diagnostics: EAR, MOR,
PERCLOS coverage, blink/yawn counts, eye-closure duration, head angles,
looking-away and face-absence durations, reason codes, FPS, inference/pipeline
latency, frame metadata, and session diagnostics.

**Start/Stop Monitoring** owns the CameraX processing lifecycle. Stopping
monitoring releases the camera and alert output; starting creates a fresh DMS
processing controller. Research recording is separate: stopping a recording
does not stop monitoring. Stopping monitoring finalizes an active recording
first and then releases the camera and alert output. No new observations are
written while monitoring is off.

**Research Session** preserves the Milestone 9 workflow: pseudonymous Subject
ID, generated Session ID, explicit Start/Stop, elapsed duration, saved-session
selection, and user-controlled JSONL export through the Storage Access
Framework.

## UI architecture

```text
CameraX PreviewView + background analyzer
                  |
       validated DMS processing pipeline
                  |
          immutable CameraPreviewState
                  |
        DmsViewModel (StateFlow)
             /              \
     Compose Driver UI    recording controller
                            |
                    background JSONL writer
```

Compose renders state and sends user intent to `DmsViewModel`; it does not
calculate EAR/MOR, update temporal monitors, classify risk, schedule alerts,
or write JSONL. Camera and MediaPipe analysis remain on the existing dedicated
analysis executor, while recording I/O remains on its writer executor.

## Responsive behavior

- Portrait/compact screens stack the camera over a scrollable dashboard.
- Landscape or width of at least 760 dp uses camera and dashboard side by side.
- Camera preview and landmark overlay share one clipped container, preserving
  the validated CameraX output transform, rotation, crop, and mirroring.
- Safe drawing insets prevent controls from colliding with system bars.
- The dashboard scrolls on small screens instead of shrinking diagnostics into
  unreadable text.

## Safety and privacy

Processing remains on device. Recording is opt-in and stores numerical
observations and events, not raw video or audio. This is an educational
prototype, not an automotive-certified safety system.

## Known limitations

- Device font scaling and foldable/posture-specific layouts need broader
  hardware testing.
- Landscape uses a fixed bounded diagnostics column rather than a dedicated
  tablet navigation pattern.
- A camera or permission error moves monitoring to `ERROR`; the user must use
  Start Monitoring after correcting the external cause to retry.

## UI V1 functional correction

Monitoring now has an explicit `STOPPED`, `STARTING`, `ACTIVE`, or `ERROR`
state independent from the recording controller's state. Start Recording is
available only while monitoring is truly ACTIVE. Stop Recording finalizes only
the JSONL session and leaves CameraX, MediaPipe, risk evaluation, and alerts
running. Stop Monitoring first requests safe finalization when recording is
active, waits for that completion callback, and only then releases monitoring.
The camera badge, risk badge, alert panel, and controls all render this same
authoritative state, so a stopped app no longer displays STARTING.

## Android 0.9.1 physical validation

The update was installed over `0.9.0` on Samsung SM-A336B (Android 16). The
running app reported `MONITORING ACTIVE` and held the front camera. A manual
recording was started and then stopped: its JSONL file was finalized while the
UI remained ACTIVE and the camera remained open. A second recording was then
started before pressing Stop Monitoring: the session was finalized, the UI
reported `MONITORING STOPPED`/`CAMERA OFF`, and CameraX released the front
camera. Starting monitoring again returned the UI to ACTIVE. No fatal process
exception occurred during these transitions.

Deliberate repeated-blink acceptance still requires the user to perform the
documented eye test under the intended phone position and lighting; automation
cannot physically reproduce the user's eyelid motion. Synthetic low-FPS and
high-PERCLOS cases cover the algorithmic transition meanwhile.
