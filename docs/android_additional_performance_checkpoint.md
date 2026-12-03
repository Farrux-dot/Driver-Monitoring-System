# Android Milestone 12 additional thermal and performance checkpoint

This checkpoint measures the existing Android DMS without changing facial
features, temporal monitors, head pose, risk decisions, alert policy, UI, or
JSONL definitions. It remains part of Milestone 12 and does not begin
Milestone 13.

## Benchmark build

The `benchmark` variant is release-like and installs alongside the development
app as `com.example.dms.benchmark`. It is non-debuggable, profileable from the
Android shell, signed with the local debug key for installation, and does not
include debug-only Compose tooling. Code shrinking is intentionally disabled
so this checkpoint isolates debug-runtime overhead without introducing R8
behavior changes.

Build it from the `android` directory:

```powershell
.\gradlew.bat :app:assembleBenchmark
```

The APK is written to
`app\build\outputs\apk\benchmark\app-benchmark.apk`. Installing it does not
replace the existing `com.example.dms` development app.

## Why wireless ADB is required

The external probe uses ADB to collect process CPU, PSS, battery temperature,
thermal status, and structured `DmsPerformance` log records. A USB ADB cable
powers the phone and invalidates an unplugged battery test. Wireless ADB keeps
diagnostic access while the cable is physically disconnected.

The computer and phone must remain on the same trusted Wi-Fi network. Enable
Wireless debugging only for the test and disable it afterward. The device
serial or IP address is used only to select the ADB transport and is not saved
in the benchmark output.

## Controlled conditions

Use the same conditions for both runs:

- phone physically stationary at the same camera distance;
- stable indoor lighting and the same 720 x 960 upright analysis image;
- adaptive brightness off and a fixed brightness value recorded by the probe;
- battery saver off and unnecessary foreground/background apps closed;
- benchmark build, MediaPipe CPU delegate, and CameraX latest-frame policy;
- phone unplugged for the full measured interval;
- Android initial thermal status no higher than `MODERATE`;
- Test B starts only after cooling back to a comparable thermal state.

Do not use active refrigeration, ice, or condensation-producing cooling. Let
the phone cool naturally at room temperature with the screen off and the app
stopped. Stop immediately for an Android overheating warning, unusual physical
heat, or a `CRITICAL` thermal state. The probe automatically stops at
`CRITICAL`, but the user remains responsible for responding to visible device
warnings.

## Probe safeguards and outputs

`tools\performance_probe.ps1` now:

- records app/build, brightness, initial power, battery, and thermal metadata;
- can require an unplugged phone;
- rejects a start above the configured initial thermal level;
- samples Android thermal status throughout the run;
- stops if the DMS leaves the foreground, power is attached, the app exits, or
  the configured abort thermal level is reached;
- preserves partial results and records the actual stop reason and duration;
- creates beginning, middle, end, whole-run median, and sampled-p95 summaries.

The skipped-frame value remains a timestamp-gap estimate relative to nominal
30 FPS, not an authoritative CameraX discard count. Sampled p95 latency is
calculated from the five-second `DmsPerformance` diagnostic samples rather than
from every analyzed frame.

## Test A monitoring only

1. Confirm the phone is cool, unplugged, and connected through wireless ADB.
2. Open **DMS Performance Benchmark**, grant camera permission, select
   Developer Mode, and start monitoring. Do not start recording.
3. From the repository's `android` directory, run:

   ```powershell
   .\tools\performance_probe.ps1 `
     -AdbPath "D:\Android\Sdk\platform-tools\adb.exe" `
     -DeviceSerial "PHONE_IP:5555" `
     -PackageName "com.example.dms.benchmark" `
     -DurationMinutes 30 `
     -SampleIntervalSeconds 15 `
     -PhaseLabel "cool_unplugged_monitoring_only" `
     -RequireUnplugged `
     -MaximumInitialThermalStatus MODERATE `
     -AbortAtThermalStatus CRITICAL
   ```

4. Keep the DMS foreground and the phone stationary. Record any visible
   overheating warning or early stop.
5. Stop monitoring after the probe completes. Allow the phone to cool naturally
   to a comparable battery temperature and Android thermal status.

## Test B monitoring and JSONL recording

1. Reconfirm the unplugged state and comparable initial thermal condition.
2. Start monitoring, enter a non-personal research Subject ID such as
   `PERF_COOL_01`, and start recording.
3. Run the same probe with only the phase label changed:

   ```powershell
   .\tools\performance_probe.ps1 `
     -AdbPath "D:\Android\Sdk\platform-tools\adb.exe" `
     -DeviceSerial "PHONE_IP:5555" `
     -PackageName "com.example.dms.benchmark" `
     -DurationMinutes 30 `
     -SampleIntervalSeconds 15 `
     -PhaseLabel "cool_unplugged_recording" `
     -RequireUnplugged `
     -MaximumInitialThermalStatus MODERATE `
     -AbortAtThermalStatus CRITICAL
   ```

4. Stop recording after the probe and confirm monitoring continues.
5. Confirm the session reports a saved JSONL file, then stop monitoring.

## Interpretation

Compare the two run directories under `android\build\performance`. Use actual
duration and stop reason, not only the requested duration. Compare first,
middle, and final thirds for FPS, inference, processing, capture-to-decision,
CPU, PSS, native heap, battery temperature, and thermal state. Recording
overhead should be based on differences between comparable cool-start runs.

Battery discharge per hour may be estimated as:

`battery percentage-point decrease / measured hours`

This is a coarse estimate. Thirty-minute integer battery readings have limited
resolution and can be affected by battery-gauge smoothing, display brightness,
and initial state of charge. No heat or FPS conclusion is valid unless the
thermal transition and performance change occur together in the measured
timeline.

## Pending physical validation

The checkpoint is not complete until both physical runs have been performed.
Do not report unplugged battery consumption, cool-start throughput, thermal
stability, or recording overhead as measured results before those run files
exist and have been reviewed.
