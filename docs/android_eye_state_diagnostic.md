# Android Milestone 8 eye-state and persistent-L3 diagnostic

## Reported failure

The physical phone detected a face and 478 landmarks while visibly open eyes
were reported as EAR `0.181`, continuously closed, PERCLOS `1.00`, drowsiness
score `100`, `HIGH_RISK`, and L3. Alert timing was operating on incorrect input;
changing cooldowns or suppressing L3 would have hidden the defect.

## Root cause

MediaPipe landmarks are normalized independently by image width and image
height. The old Desktop and Android implementations calculated Euclidean
distance directly from those normalized X/Y values. That is valid only for a
square image.

For an upright portrait Android frame of `720×960`, a mostly vertical-to-
horizontal ratio is compressed by `720/960 = 0.75`:

```text
normalized EAR ≈ pixel-space EAR × image_width / image_height
pixel-space EAR ≈ normalized EAR × image_height / image_width
```

The reported `0.181` therefore corresponds approximately to:

```text
0.181 × 960 / 720 = 0.241
```

That is above the unchanged closed-eye threshold of `0.21`. The incorrect
coordinate space was the primary cause of the false continuous closure and its
downstream PERCLOS, score, risk, and L3 alert.

The fix scales normalized X differences by upright image width and normalized Y
differences by upright image height before calculating EAR or MOR distances.
Desktop and Android now consume the same image dimensions and shared fixtures.

## Landmark and camera verification

The six-point contour sets are valid, but their anatomical labels were
reversed. They now match MediaPipe definitions:

- anatomical left eye: `362, 385, 387, 263, 373, 380`;
- anatomical right eye: `33, 160, 158, 133, 153, 144`.

Swapping these labels does not change average EAR, but it corrects per-eye
diagnostics and future left/right log semantics.

CameraX pixels are rotated into an upright bitmap before MediaPipe inference.
For the tested phone, a raw quarter-turn frame becomes an upright `720×960`
analysis image. Those upright dimensions are passed to feature geometry.
Analysis landmarks remain unmirrored; CameraX mirroring is preview-only.
Distance ratios are also mathematically unchanged by an X-axis mirror, and an
automated test verifies this property.

## Threshold assessment

The `0.21` threshold was not changed. After geometry correction, the physical
open-eye sample measured `0.258`, safely above it. Therefore threshold raising
was neither necessary nor scientifically justified for this defect.

Per-driver calibration is still recommended before broader evaluation because
neutral open-eye EAR varies with facial anatomy, glasses, camera placement,
head pose, illumination, and landmark quality. A future calibration workflow
should collect a quality-controlled neutral-open baseline and validate its
derived threshold against deliberate blinks and closures. It should not adapt
from unverified frames or silently learn while the eyes may be closed.

## Temporal and risk behavior

- An OPEN measurement immediately resets active closure duration to zero.
- A normal short CLOSED interval is counted once as a blink when it reopens.
- A prolonged closure is not miscounted as a normal blink.
- Missing landmarks produce `UNKNOWN`, reset active closure duration, and are
  excluded from observable PERCLOS time.
- PERCLOS is time-weighted, so equivalent transitions at 10 FPS and 30 FPS
  produce the same result.
- Reopening ends the current closure immediately, but legitimate historical
  closed time remains in the 60-second PERCLOS window and declines as valid open
  time accumulates.
- Android `0.7.2` requires 1.0 second of continuous valid reopening before an
  acute high-risk closure is cleared. Elevated historical PERCLOS remains
  visible and produces an analytical `DROWSY` state for at most two additional
  seconds, but does not keep L3, audio, or vibration active. Current risk then
  returns to `NORMAL` while PERCLOS continues its natural rolling decay. The
  alert manager returns L0 for this historical-only condition, cancels device
  output, and the visual latch shows the cleared event for two seconds before
  hiding it.
- `UNKNOWN` eye observations restart the one-second recovery confirmation;
  they are never treated as proof that the eyes reopened.

## Automated verification

The shared facial-geometry fixture now includes a portrait case whose direct
normalized EAR would be `0.18` but whose pixel-corrected EAR is `0.24`. Desktop
Python and Android Kotlin independently reproduce `0.24` from identical
landmark inputs.

Additional tests cover:

- anatomical left/right contour mapping;
- mirror invariance;
- OPEN → CLOSED → OPEN at 10 FPS and 30 FPS;
- normal blink and prolonged-closure reopening;
- missing-landmark interruption;
- time-weighted PERCLOS at different FPS values;
- risk L3 → NORMAL de-escalation;
- L0 decision and retained-warning expiry.

## Physical-device result

Android `0.7.1` (`versionCode 8`) was installed on Samsung SM-A336B. With 478
landmarks and visibly open eyes, the steady diagnostic view reported:

- EAR `0.258` (`L 0.257`, `R 0.258`);
- eye state `open`;
- closure duration `0.00 s`;
- PERCLOS `0.05` after 31.3 observable seconds;
- drowsiness `normal`, score `0.0`;
- risk `NORMAL`;
- alert L0.

No Android runtime or camera errors were present in the filtered log.

## Android 0.9.1 repeated-blink correction

Device-session diagnostics exposed a second failure mode: the two anatomical
eye contours could disagree significantly during blinking, glasses glare, or
partial landmark noise. Feeding their arithmetic mean to the temporal tracker
allowed one strongly compressed contour to drag the pair below `0.21`, joining
separate blinks into apparent continuous closure at low analyzed FPS.

The raw left, right, and average EAR values are unchanged. For the binary
closure decision, the tracker now uses `max(leftEar, rightEar)`. Therefore both
eyes must independently be below the same existing `0.21` threshold. This is
not a threshold increase: it is an explicit bilateral-evidence rule. Developer
Mode displays average EAR, bilateral closure EAR, and both per-eye values.

The rolling PERCLOS calculation is also unchanged and never reset to hide an
event. When current eye evidence is open and the score is elevated only by
PERCLOS history, the scorer marks `PERCLOS_ONLY`. That history remains
available as supporting fatigue evidence (for example with a sustained yawn),
but by itself it cannot be reported as a current continuous closure or acute
HIGH_RISK/L3 event.

## Manual physical validation procedure

1. Start the app facing the camera in normal lighting and keep both eyes open.
   Confirm left, right, and average EAR remain above the displayed decision
   threshold used by the build (`0.21`), eye state is `open`, and closure is
   `0.00 s`.
2. Blink normally several times. Each closure should be brief, reopening should
   immediately show `open` and `0.00 s`, and the blink count should increment
   once per valid blink.
3. Close both eyes for longer than `0.8 s`. Confirm closure duration increases
   using elapsed seconds. Reopen and confirm it immediately resets to `0.00 s`.
4. Temporarily cover the eye landmarks or move partly out of view. Confirm the
   eye state becomes `unknown`; that interval must not increase observable
   PERCLOS time or closure duration.
5. Continue looking normally after a deliberate closure. PERCLOS may remain
   temporarily elevated because it is a rolling 60-second measurement, but it
   must fall as valid open-eye time accumulates. Once evidence is normal, risk
   must become `NORMAL` and alert L0. A retained banner, if shown, must say
   `RECENT EVENT — CLEARED` and disappear after two seconds.

Record lighting, camera angle, glasses, EAR range, and any failure when applying
this procedure. This prototype remains unsuitable as a certified safety system.
