# Android Milestone 10: Jetpack Compose UI V1

Android `0.9.0` wraps the validated on-device DMS pipeline in a responsive
Compose interface. This milestone changes presentation and lifecycle
coordination only; facial features, temporal monitors, head pose, risk rules,
alert escalation, recovery timings, and JSONL schema remain unchanged.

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
does not stop monitoring, and stopping monitoring does not silently finalize
an active recording. No new observations are written while monitoring is off.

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
- A recording left active while monitoring is stopped remains an active
  session but receives no frame observations until monitoring restarts or the
  user stops the session.
