# Android Milestone 3: CameraX preview

This milestone proves the Android camera pipeline before facial-landmark or DMS
logic is introduced. It is a preview and frame-delivery foundation, not a driver
monitoring implementation.

## Pipeline

```text
Front camera
    ├── Preview use case → PreviewView → Compose UI
    └── ImageAnalysis use case → single background executor → metrics → Compose UI
```

Both use cases are bound to `MainActivity`'s lifecycle through
`ProcessCameraProvider`. CameraX therefore stops camera work when the activity is
not active. Compose owns the controller only while the permission-approved
preview screen is present.

## Frame analysis behavior

- `ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST` prevents stale-frame queues.
- A dedicated single-thread executor keeps analyzer work off the Android UI
  thread.
- Every `ImageProxy` is closed in a `finally` block.
- The requested analysis size is 1280 × 720. CameraX may choose the nearest
  supported size, which is reported in the overlay after display rotation.
- Capture FPS uses the CameraX image timestamp for frames delivered to the
  analyzer.
- Analyzed FPS uses completion timestamps. These two rates are expected to be
  similar until real inference is added.
- Analyzer latency currently measures pipeline overhead only; it is not
  MediaPipe inference latency.

CameraX may drop frames before the analyzer callback when future processing is
slower than capture. Consequently, the displayed capture rate means frames
delivered to analysis, not every exposure produced by the sensor.

## Permission and privacy behavior

The app requests `android.permission.CAMERA` at runtime. If permission is denied,
it displays a clear explanation and an **Allow camera** action instead of trying
to initialize CameraX. Permission is rechecked when the activity resumes.

This milestone does not store frames, write session logs, perform network
uploads, or infer driver state.

## Build and test

From the `android` directory in PowerShell:

```powershell
$env:JAVA_HOME = 'D:\Android\Studio\android-studio\jbr'
$env:GRADLE_USER_HOME = 'D:\Android\GradleUserHome'
.\gradlew.bat :app:testDebugUnitTest :dms-core:test :app:assembleDebug
```

Hardware-independent tests cover rolling FPS estimation, timestamp reset, and
rotation-aware frame dimensions. Physical-device validation must additionally
confirm permission handling, front-camera selection, visible preview, changing
FPS counters, lifecycle shutdown, and absence of fatal logs.

## Deliberately excluded

- MediaPipe model assets and face landmarks
- EAR, MOR, PERCLOS, head pose, distraction, and face presence
- temporal monitoring, risk states, and alerts
- Android session logging

Those capabilities remain separate later milestones so camera failures are not
confused with inference or decision-logic failures.
