# Android Milestone 12: performance validation

Android `0.11.0` adds measurement instrumentation without changing facial
features, temporal monitors, head pose, risk decisions, or alert policy.

## What is measured

| Metric | Meaning | Important limitation |
|---|---|---|
| Capture FPS | Frames delivered to the CameraX analyzer, calculated from image timestamps | CameraX does not expose the sensor's pre-backpressure frame count |
| Analyzed FPS | Completed analysis/decision iterations per second | Includes MediaPipe, feature extraction, monitoring, risk, and alerts |
| Inference latency | MediaPipe Face Landmarker call duration | Does not include the rest of the decision pipeline |
| Processing latency | Analyzer entry through completed risk/alert decision | Does not include time before CameraX delivered the frame |
| Capture-to-decision latency | Image timestamp through completed decision, when the timestamps share a valid monotonic time base | Falls back to processing latency in JSONL when the device timestamp is invalid |
| Estimated skipped frames | Timestamp gaps relative to the requested nominal 30 FPS | Estimate only; a camera actually negotiating a lower FPS can overestimate it |
| Process CPU | Process CPU milliseconds divided by elapsed wall milliseconds over each sample interval | May exceed 100% when multiple app threads use more than one core |
| Memory | Android total proportional set size (PSS) and allocated native heap | PSS can fluctuate with OS and shared-library accounting |
| Battery | Capacity, charging state, and vendor-reported instantaneous current | Current sign is vendor-specific; USB charging invalidates discharge-rate tests |
| Thermal | Android `PowerManager` thermal status | Some vendors expose only coarse or delayed levels |

Resource metrics are sampled once every five seconds. A structured
`DmsPerformance` logcat record is emitted for every resource sample and the
same live measurements are visible in Developer Mode. Research JSONL retains
the cross-platform schema; its existing performance object now records the
validated capture-to-decision value and the documented skipped-frame estimate.

## Reproducible physical-device procedure

1. Charge the phone to a known level, close unrelated foreground apps, disable
   battery saver, and let the device return to room temperature.
2. Keep the phone fixed, use the same lighting and face distance, open Android
   DMS, select Developer Mode, and start monitoring. Do not start recording.
   Keep the display awake for the full run. The probe records a
   `dms_foreground` column; discard any interval where it is `False` rather
   than mixing lifecycle-stopped samples into the performance result.
3. Run a five-minute warm-up probe from the repository's `android` directory:

   ```powershell
   .\tools\performance_probe.ps1 -AdbPath "D:\Android\Sdk\platform-tools\adb.exe" -DurationMinutes 5 -PhaseLabel warmup
   ```

4. Run at least 30 minutes without recording. For release-quality validation,
   60 minutes is preferred:

   ```powershell
   .\tools\performance_probe.ps1 -AdbPath "D:\Android\Sdk\platform-tools\adb.exe" -DurationMinutes 30 -PhaseLabel monitoring_only
   ```

5. Start a research recording in the app and repeat the same duration using
   `-PhaseLabel recording`. Stop recording afterward; monitoring must continue.
6. For a valid battery-consumption comparison, repeat unplugged with the same
   display brightness and test duration. Do not infer discharge consumption
   from a USB-powered run.
7. Compare the first, middle, and final thirds of `app_performance.log` and
   `external_samples.csv` under `android/build/performance/`.

## Acceptance checks

- Capture/analyzed FPS and latency should stabilize after warm-up rather than
  continuously degrade.
- PSS/native heap may warm up, but must not grow monotonically without a later
  plateau or garbage-collection recovery.
- Recording-on results should be compared with monitoring-only medians; JSONL
  writing is already isolated on a dedicated single-thread executor.
- A move to `SEVERE` thermal status, concurrent FPS loss, or persistent latency
  growth is evidence of thermal throttling.
- The latest-frame strategy should bound decision latency. A rising skipped
  estimate with stable latency means work is being discarded instead of stale
  frames being queued, which is the intended safety tradeoff.
- Trigger a prolonged closure and a sustained look-away during a supervised,
  stationary test. Confirm risk/alert timing, audio/vibration, and recovery
  remain consistent with the configured temporal rules.

The probe collects device model/version and performance counters only. It does
not collect camera pixels, raw video, audio, names, or device identifiers.

The first measured Samsung SM-A336B debug-build results are recorded in
`android_performance_results_sm_a336b_2026-10-12.md`.

## Platform constraints

Performance depends on lighting, face geometry, background processes, device
temperature, power mode, and vendor camera behavior. A debug APK adds runtime
overhead and is not a substitute for a profiled release build. The results are
prototype measurements, not automotive timing guarantees.
