# Android 0.11.0 physical performance results

Date: 2026-10-12  
Device: Samsung SM-A336B  
OS: Android 16 (API 36)  
App: Android DMS 0.11.0 debug APK (version code 15)  
Camera: front, negotiated upright analysis image 720 × 960  
Power: USB connected and reporting charging  
Configuration: foreground monitoring, CameraX latest-frame backpressure,
MediaPipe CPU delegate, on-device processing

No raw video, audio, personal name, or device identifier was collected.

## Test scope

A one-minute collector smoke test was followed by two controlled foreground
runs using `android/tools/performance_probe.ps1`:

- monitoring only: 358.4 seconds, 23 external samples and 74 app samples;
- recording enabled: 354.9 seconds, 23 external samples and 73 app samples.

Every controlled external sample confirmed DMS was the foreground activity.
An earlier 469-second attempt is excluded from the sustained comparison because
the launcher became foreground after about half of it. CameraX closed and CPU
dropped to zero as required by Milestone 11, demonstrating lifecycle safety but
not continuous-monitoring performance.

The phone could not reach a cold thermal state while connected in the available
USB/tethering setup. The controlled monitoring-only run remained `SEVERE` for
all 74 thermal samples. The later recording run contained 52 `SEVERE` and 21
`CRITICAL` samples. These are measured hot-device results, not cold baselines.

## Monitoring-only trends

Values below are medians for the first, middle, and final thirds.

| Metric | Beginning | Middle | End | Whole-run median |
|---|---:|---:|---:|---:|
| Capture/delivered FPS | 11.79 | 13.00 | 13.29 | 13.00 |
| Analyzed FPS | 11.18 | 13.37 | 13.51 | 13.13 |
| MediaPipe inference (ms) | 59.89 | 56.68 | 59.22 | 59.05 |
| Processing/decision pipeline (ms) | 86.33 | 77.17 | 77.94 | 78.35 |
| Capture-to-decision age (ms) | 241.24 | 216.08 | 216.71 | 225.31 |
| App total PSS (MB) | 196.61 | 197.32 | 197.94 | 197.26 |
| Native heap (MB) | 56.77 | 56.95 | 57.04 | 56.89 |
| Process CPU (%) | 171.88 | 187.62 | 185.08 | 180.99 |

Android CPU percentage is expressed relative to one core, so 181% is about
1.81 cores of process CPU time. The independent `top` median was 178%, which
agrees with the in-app estimator.

Memory did not show unbounded growth. Third-median PSS rose approximately
1.33 MB, while native heap rose approximately 0.27 MB and was already close to
a plateau. FPS improved after the early segment; latency did not degrade over
time.

Battery capacity changed from 59% to 57% and battery temperature from 34.9 °C
to 36.2 °C. Because Android reported USB charging throughout, this is only an
observation; it is not a valid battery-consumption rate.

## Recording-enabled trends

| Metric | Beginning | Middle | End | Whole-run median |
|---|---:|---:|---:|---:|
| Capture/delivered FPS | 13.51 | 14.10 | 13.51 | 13.51 |
| Analyzed FPS | 13.92 | 13.86 | 13.37 | 13.68 |
| MediaPipe inference (ms) | 46.19 | 59.88 | 58.59 | 58.09 |
| Processing/decision pipeline (ms) | 65.53 | 77.41 | 76.17 | 75.44 |
| Capture-to-decision age (ms) | 211.37 | 226.22 | 219.34 | 215.56 |
| App total PSS (MB) | 199.36 | 198.73 | 199.21 | 199.14 |
| Native heap (MB) | 57.67 | 57.77 | 57.86 | 57.77 |
| Process CPU (%) | 184.15 | 182.04 | 182.23 | 183.30 |

The finalized session contained 5,411 schema-compatible observations over
409.969 seconds, including setup before and finalization after the controlled
probe. Monitoring stayed active after Stop Recording.

Battery capacity changed from 57% to 56% and battery temperature from 36.6 °C
to 37.6 °C. The same USB-charging limitation applies.

## Recording comparison

| Whole-run median | Monitoring only | Recording | Relative difference |
|---|---:|---:|---:|
| Capture/delivered FPS | 13.00 | 13.51 | +3.9% |
| Analyzed FPS | 13.13 | 13.68 | +4.2% |
| Inference latency | 59.05 ms | 58.09 ms | -1.6% |
| Processing latency | 78.35 ms | 75.44 ms | -3.7% |
| Capture-to-decision age | 225.31 ms | 215.56 ms | -4.3% |
| App PSS | 197.26 MB | 199.14 MB | +1.0% |
| Native heap | 56.89 MB | 57.77 MB | +1.5% |
| Process CPU | 180.99% | 183.30% | +1.3% |

The recording run happened later and at a worse thermal level, so small
apparent improvements must not be interpreted as recording making inference
faster. The measured differences show no material camera/analysis penalty from
JSONL writing. The approximately 1% PSS and 1.3% CPU differences are small
relative to ordinary device variation.

## Skipped-frame estimate

The nominal-30-FPS timestamp-gap estimate was 56.5% during monitoring-only and
50.4% during recording. CameraX does not expose an authoritative discard count,
and the camera may have negotiated below 30 FPS, so these percentages are upper
bound-style diagnostics rather than exact dropped-frame measurements. The key
behavior is that analyzed FPS stayed close to delivered FPS and decision age
remained bounded: latest-frame backpressure discarded work instead of building
an ever-growing stale queue.

## Alert responsiveness

- The controlled natural observations produced transient L1 distraction and
  returned to L0; no warning remained stale.
- Shared temporal/risk fixtures and Android JVM tests verify configured
  escalation and recovery thresholds independent of FPS.
- Physical instrumentation successfully emitted an L3 alarm-stream tone and
  vibration, then verified historical-PERCLOS recovery cancels active output.
- No supervised prolonged-closure/L3 behavior exercise was performed during
  the sustained probe. Automated timeline results must not be misrepresented
  as a measured human-response latency.

## Bottlenecks and optimization decision

1. MediaPipe inference is the largest measured compute stage: approximately
   58–59 ms of a 75–78 ms processing median.
2. The device was already thermally severe and later became critical. Thermal
   management is a material real-world constraint.
3. Capture-to-decision age (approximately 216–225 ms) is materially higher
   than in-app processing time, indicating camera delivery/backpressure delay
   in addition to inference compute.
4. Delivered/analyzed throughput was approximately 13 FPS in the hot debug
   configuration, below the requested nominal 30 FPS.
5. JSONL recording was not a meaningful bottleneck in this comparison.

No detection or alert optimization was applied. This one hot-device debug run
does not justify changing resolution, delegate, feature frequency, or validated
behavior. Candidate optimizations should first be benchmarked with a profiled
release APK on a cooled, unplugged phone, then protected by behavioral parity
tests.

## Limitations

- Debug-build results include instrumentation and debug runtime overhead.
- A valid unplugged battery-consumption test remains outstanding.
- A cold-baseline and at least 30–60 minute uninterrupted session remain
  recommended for release-candidate qualification.
- CPU, thermal, current, and memory reporting varies by Android vendor.
- This educational prototype is not an automotive timing or safety guarantee.
