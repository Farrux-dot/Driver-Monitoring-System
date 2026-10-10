# Android Milestone 6: temporal eye and mouth monitoring

This milestone adds pure Kotlin temporal observations for eye state, blinks,
prolonged eye closure, rolling PERCLOS, mouth state, and sustained
mouth-opening/yawn events. It does not add drowsiness scores, head pose, risk
decisions, or alerts.

## Timing model

The live app passes `SystemClock.elapsedRealtimeNanos()` to the monitoring core
after converting it to seconds. This monotonic clock is unaffected by wall-clock
or time-zone changes. Durations are calculated from timestamps; no behavior
depends on frame count or assumed FPS.

The approved Desktop-parity configuration remains:

| Observation | Rule |
| --- | --- |
| closed eye | average EAR `< 0.21` |
| blink | closure `>= 0.05 s` and `< 0.80 s` |
| prolonged closure | closure `>= 0.80 s` |
| open mouth | MOR `>= 0.35` |
| sustained yawn observation | open mouth `>= 1.50 s` |
| PERCLOS | closed time / observed eye time over `60 s` |
| PERCLOS readiness | at least `15 s` of valid eye observations |

A prolonged closure is deliberately not also counted as a blink. A yawn is
counted when a qualifying sustained mouth opening ends. These are observable
camera behaviors, not diagnoses of fatigue or a medical condition.

## Missing observations

When MediaPipe has no face, a required landmark is invalid, or feature
extraction fails, Android sends `null` EAR and MOR rather than zero. The eye and
mouth states become `UNKNOWN`, active closure/open timers are interrupted, and
no blink or yawn is invented. UNKNOWN eye intervals contribute to neither the
numerator nor denominator of PERCLOS.

When the Android lifecycle stops the camera, an UNKNOWN sample is inserted on
the same analysis executor. Time spent while the camera is inactive is
therefore excluded instead of being attributed to the last visible state.

## Threading

CameraX, MediaPipe, feature geometry, and all temporal state run serially on the
existing camera-analysis executor. Compose only receives immutable observation
snapshots. This avoids moving inference onto the UI thread and preserves event
ordering.

## Desktop parity tests

The shared synthetic timelines are:

- `eye_closure_timeline_v1.json`: blink, prolonged closure, recovery, and loss;
- `yawn_timeline_v1.json`: brief mouth movement, sustained opening, and loss;
- `perclos_timeline_v1.json`: valid open/closed time, UNKNOWN intervals, minimum
  coverage, and rolling-window pruning.

Python executes these samples through the Desktop trackers. Kotlin executes the
same files through the Android core and compares states, counters, durations,
PERCLOS, and coverage with a `1e-12` numerical tolerance.

## Physical-device validation

Android app `0.5.0` (`versionCode 5`) was installed on a Samsung Galaxy A33
(`SM-A336B`). The live screen showed 478 landmarks and changing elapsed-time
observations for eye state, closure duration, blink count, mouth state, yawn
count, and PERCLOS at approximately 16 analyzed FPS. One captured observation
reported an EAR of `0.174`, a `0.77 s` current closure, 16 accumulated blinks,
two accumulated sustained mouth-opening events, and a populated 60-second
PERCLOS window.

The app was also sent to the background for three seconds and resumed. The
current closure duration restarted from the new visible observation instead of
including background time, confirming that inactive-camera time was marked
unknown. No Android runtime or DMS camera errors appeared in the filtered log.
These values validate data flow and timing behavior only; they are not evidence
that the inherited thresholds are calibrated for this driver or device.

## Limitations

The thresholds are inherited from the current prototype configuration and are
not universal calibration values. Glasses, occlusion, lighting, camera angle,
facial geometry, speaking, and landmark jitter can alter EAR/MOR observations.
The Android app remains an educational prototype and is not an
automotive-certified safety system.
