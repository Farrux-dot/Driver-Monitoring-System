# Android Milestone 8: Risk engine and alerts

This milestone ports the approved Desktop risk and alert rules to pure Kotlin,
then connects their output to Android presentation, audio, and vibration. It is
an educational prototype, not an automotive-certified warning system.

## Separation of responsibilities

```text
Milestones 6–7 observations
  -> DrowsinessAssessor          pure Kotlin
  -> RiskEngine                  pure Kotlin
  -> AlertManager                pure Kotlin
  -> VisualAlertLatch            pure Kotlin
       |              |
       |              +-> Compose alert banner
       +-> rate-limited emission request
                         -> AndroidAlertSignalEmitter
                            -> alarm-stream tone + vibration
```

The risk engine and alert timing policy contain no Android UI, audio, vibration,
camera, or lifecycle imports. Device output is an adapter in the Android app
module. Camera analysis, risk evaluation, and output requests run on the camera
analysis executor rather than the Compose UI thread.

## Drowsiness assessment

The score matches Desktop:

```text
score = 100 × (0.70 × normalized PERCLOS + 0.30 × normalized current closure)
```

PERCLOS is normalized between 0.25 and 0.40. Current eye closure is normalized
against 1.5 seconds. Scores below 35 are `NORMAL`, scores from 35 to below 65
are `ELEVATED`, and scores at least 65 are raw `HIGH` evidence. A raw high score
becomes an active `HIGH` state only when supported by a current prolonged
closure, or while a prior acute closure is waiting for confirmed reopening.
Until 15 seconds of valid eye
observations exist, the state is `INSUFFICIENT_DATA`; no drowsiness alert is
generated from that condition.

Reopening requires 1.0 second of continuous valid `OPEN` observations before
the acute state clears. `UNKNOWN` observations restart that confirmation. The
60-second PERCLOS window is never reset during recovery. If PERCLOS still
produces a high historical score, the effective state is capped at `ELEVATED`
and marked `HISTORICAL_PERCLOS_ONLY` only inside this explicit post-event
recovery mode. High PERCLOS outside recovery retains normal HIGH eligibility.

## Risk precedence and reason codes

Rules are evaluated in this order:

1. Sustained face absence -> `FACE_NOT_DETECTED` / `sustained_face_absence`.
2. High drowsiness -> `HIGH_RISK` / `high_drowsiness`.
3. Looking away continuously for 10 seconds -> `HIGH_RISK` /
   `continuous_looking_away`.
4. Elevated drowsiness plus looking away -> `HIGH_RISK` /
   `elevated_drowsiness`, `looking_away`.
5. Elevated drowsiness -> `DROWSY` / `elevated_drowsiness`, or
   `historical_perclos_evidence` after confirmed reopening.
6. Sustained looking away -> `DISTRACTED` / `looking_away`.
7. Insufficient eye data, brief face loss, or unavailable pose ->
   `MONITORING_LIMITED`.
8. Otherwise -> `NORMAL`.

Sustained mouth opening is supporting evidence only. It appends
`sustained_mouth_opening` to an elevated/high drowsiness reason list but never
creates a risk state by itself. A Face Landmarker inference exception is treated
as unavailable evidence, not as proof of driver absence.

## Alert timing

| Level | Condition | Android output |
| --- | --- | --- |
| L0 | `NORMAL` or `MONITORING_LIMITED` | No alert |
| L1 | New `DISTRACTED`, `DROWSY`, or `FACE_NOT_DETECTED` | Visual warning |
| L2 | Same risk remains active for 3 seconds | Visual, tone, vibration |
| L3 | `HIGH_RISK` | Immediate visual, tone, vibration |

L2 device emissions have a 10-second cooldown. L3 emissions have a 4-second
cooldown. Frames inside the cooldown retain the active visual state but do not
replay audio or vibration. A transition into L3 may emit immediately even if a
lower-level signal occurred recently.

When risk clears, the most recent visual message remains for two seconds and is
explicitly labeled `RECENT EVENT — CLEARED`. It is rendered as an overlay, so
showing or hiding it does not resize the camera preview or diagnostics panel.
Held messages never re-trigger audio or vibration.

Historical-only PERCLOS remains visible in diagnostics and keeps the analytical
risk at `DROWSY`, but sets `activeWarningRequired=false`. The alert manager then
returns L0, requests immediate cancellation of an in-progress L2/L3 tone or
vibration, and allows the visual latch to retain the prior event for two
seconds. A new prolonged closure or combined current risk bypasses this
historical-only suppression and can immediately start a new L3 event.

The analytical `DROWSY` risk from historical-only PERCLOS is limited by
`historical_perclos_risk_hold_seconds` (default `2.0`). Once that hold expires,
current risk becomes `NORMAL`; the PERCLOS value and elevated historical
drowsiness diagnostic remain untouched. Current sustained yawn, distraction,
or a new prolonged closure still takes precedence and can produce a new risk.

Camera lifecycle stops reset active alert escalation and cancel current device
output so background time is not counted as continued driver risk.

## Shared parity fixtures

- `drowsiness_scoring_v1.json` covers insufficient data, normal, elevated,
  high, and capped-score cases.
- `drowsiness_recovery_timeline_v1.json` covers closure, L3, confirmed
  reopening, elevated historical PERCLOS, device-output cancellation, retained
  visual expiry, and a legitimate new L3 event.
- `risk_cases_v1.json` covers every risk branch, precedence, and reason order.
- `alert_timeline_v1.json` covers L1/L2/L3 transitions, both cooldowns,
  duplicate suppression, recovery, and retained-warning expiry.

Desktop Python and Android Kotlin consume all three. The alert timeline is also
executed as an instrumentation test on the physical Android device.

## Physical-device validation

The `0.7.0` debug build was installed on a Samsung SM-A336B. Instrumentation
verified the native alert state timeline and that the device accepted an L3
alarm-stream tone plus vibration request. Live camera inference continued with
478 landmarks, risk `MONITORING_LIMITED` during initial PERCLOS collection, and
L0 without a false alert. Automated output tests verify API acceptance; whether
a user can hear or feel a warning depends on device volume, hardware, settings,
mounting, vehicle noise, and human factors.

## Limitations

- Risk states are deterministic prototype outputs, not ground-truth labels.
- Camera observations do not prove distraction, fatigue, impairment, or a
  medical condition.
- Alert timing has parity with the approved Desktop prototype but has not
  undergone automotive human-factors validation.
- Android alarm-stream volume and vibration intensity remain device-controlled.
- A device without a vibrator continues to show visual alerts and request audio.
- Individual EAR, PERCLOS, pose, and timing thresholds remain uncalibrated.
- Optional session logging is implemented separately in Milestone 9; alerting
  remains active and independent when recording is stopped or unavailable.
