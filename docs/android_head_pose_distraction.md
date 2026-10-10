# Android Milestone 7: Head pose and distraction

This milestone adds on-device head-pose estimation and duration-qualified
distraction observations. It preserves the approved Desktop definitions; it
does not add risk decisions, alerts, gaze estimation, or a safety claim.

## Processing path

```text
CameraX ImageAnalysis (background executor)
  -> rotate frame to upright analysis coordinates
  -> MediaPipe Face Landmarker (VIDEO mode)
  -> six shared pose landmarks
  -> OpenCV solvePnP / Rodrigues
  -> canonical yaw, pitch, roll
  -> elapsed-time distraction tracker
  -> immutable UI state
  -> Compose rendering on the UI thread
```

The CameraX analyzer keeps only the latest frame, preventing stale frames from
building up when inference is slower than capture.

## Coordinate and angle convention

Analysis coordinates are **upright and unmirrored**. The front-camera preview
is mirrored only when CameraX renders it; mirroring is not applied to the
landmarks supplied to pose estimation. The frame width and height passed to
`solvePnP` are swapped for 90-degree or 270-degree sensor rotation so they
describe the same upright coordinate space as the landmarks.

The shared face model and OpenCV camera coordinates use:

- positive X to the image right;
- positive Y down;
- positive Z forward;
- image points in pixels, derived from upright normalized landmarks;
- focal length equal to upright image width, principal point at image center,
  and zero distortion, matching Desktop V1.

OpenCV `solvePnP` produces a rotation vector. `Rodrigues` converts it to a
3-by-3 rotation matrix. Android then uses the same Euler decomposition as the
Desktop implementation:

```text
pitch = atan2(r21, r22)
yaw   = atan2(-r20, sqrt(r00^2 + r10^2))
roll  = atan2(r10, r00)
```

All angles are converted to degrees and wrapped to `[-180, 180)`. An identity
rotation therefore maps to yaw 0 degrees, pitch 0 degrees, and roll 0 degrees.
A pitch near 174 degrees is not reinterpreted as forward; it fails the forward
range check. This protects against masking a model/camera convention error by
loosening thresholds.

## Desktop-parity distraction behavior

The values remain pinned by `shared/contracts/behavior-v1.json`:

| Rule | Value |
| --- | ---: |
| Maximum forward yaw | 25 degrees |
| Maximum forward pitch | 20 degrees |
| Maximum forward roll | 25 degrees |
| Looking-away persistence / brief-glance grace | 5.0 seconds |
| Face-absence persistence | 2.0 seconds |

An out-of-range pose begins `BRIEF_GLANCE`. It becomes `LOOKING_AWAY` only
after five continuous seconds. A missing face begins `BRIEF_FACE_LOSS` and
becomes `FACE_NOT_DETECTED` after two continuous seconds. Returning forward
resets the away timer. A present face without a usable pose reports
`POSE_UNAVAILABLE` and does not accumulate looking-away time. Camera lifecycle
stops reset both timers so time while the app is inactive is not misclassified
as driver absence.

Temporal smoothing here means persistence and grace timers over monotonic
elapsed time. MediaPipe VIDEO mode also provides landmark tracking between
frames. No Android-only angle moving average was added because it would change
the approved Desktop behavior and add another delay at the forward/away
boundary.

## Cross-platform verification

`shared/fixtures/head_pose_projection_v1.json` contains projections of the
exact shared six-point 3D face model at known forward, yaw, pitch, and roll
rotations. Desktop Python and Android Kotlin consume this same fixture. The
Android device test runs the projected points through native OpenCV
`solvePnP`, rather than testing only the Euler helper.

`shared/fixtures/attention_timeline_v1.json` drives both Desktop and Android
temporal trackers through forward, brief-glance, looking-away, recovery,
brief-face-loss, face-not-detected, and unavailable-pose states.

On the connected Samsung SM-A336B, the installed `0.6.0` debug build detected
478 landmarks. A steady forward-facing sample measured approximately yaw
`+2.1`, pitch `-4.1`, and roll `+0.4` degrees and reported `FORWARD`. At that
sample it analyzed about 17.4 FPS with approximately 66.8 ms total pipeline
latency and 53.2 ms MediaPipe latency. These measurements are observations from
one device and environment, not performance guarantees.

## Known limitations

- The generic six-point face model and approximate camera matrix are not a
  per-device or per-driver calibration.
- Lens distortion is assumed to be zero. Wide-angle front cameras may show
  larger pose error near image edges.
- Head direction is not eye gaze and does not prove distraction, fatigue,
  impairment, or a medical condition.
- Thresholds are shared with the approved Desktop prototype and are not yet
  individualized.
- Pose jitter near a threshold can restart the persistence timer because an
  extra numeric smoothing filter would break current Desktop parity.
- The physical check covered the available device in portrait orientation;
  synthetic fixtures verify conventions but cannot reproduce every Android
  camera sensor and mounting configuration.
- The debug APK contains OpenCV native libraries for multiple ABIs and is much
  larger than a future ABI-split release build.

This remains an educational prototype, not an automotive-certified safety
system and not a substitute for responsible driving.
