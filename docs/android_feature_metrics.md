# Android Milestone 5: EAR and MOR

This milestone reimplements the validated Desktop per-frame eye and mouth
geometry in pure Kotlin. It does not classify eye state, count blinks, detect
yawns, calculate PERCLOS, infer drowsiness, or generate alerts.

## Runtime pipeline

```text
CameraX ImageAnalysis
        ↓
upright, unmirrored MediaPipe landmarks
        ↓
pure Kotlin geometry in dms-core
        ├── left EAR
        ├── right EAR
        ├── average EAR
        └── MOR
        ↓
diagnostic Compose values
```

The camera and MediaPipe pipeline stays on its existing analysis executor. EAR
and MOR are inexpensive geometry calculations performed immediately after a
successful landmark result. Compose receives immutable measurements and only
renders them.

## Eye Aspect Ratio

For ordered points `p1` through `p6`, Android uses the Desktop formula:

```text
EAR = (distance(p2, p6) + distance(p3, p5))
      / (2 × distance(p1, p4))
```

The landmark indices are:

- anatomical left: `362, 385, 387, 263, 373, 380`
- anatomical right: `33, 160, 158, 133, 153, 144`
- aggregate EAR: arithmetic mean of left and right EAR

Normalized landmark X and Y values have different physical scales whenever the
analysis image is not square. Distances are therefore calculated after scaling
X by the upright image width and Y by the upright image height. This preserves
pixel geometry for landscape and portrait input. Direct Euclidean distance in
normalized coordinates is incorrect for a non-square image.

## Mouth Opening Ratio

Android uses the Desktop MOR definition:

```text
MOR = distance(upper lip 13, lower lip 14)
      / distance(left corner 61, right corner 291)
```

EAR and MOR are unitless. Z is deliberately excluded, matching Desktop. Both
ratios use pixel-aspect-corrected X/Y distances.
Overlapping eye corners, overlapping mouth corners, or missing required
landmarks produce an unavailable measurement rather than zero.

## Numerical parity

`shared/fixtures/facial_feature_geometry_v1.json` is consumed independently by
Python and Kotlin tests. It includes symmetric and asymmetric eye geometries,
two mouth openings, and a portrait case whose raw normalized EAR is 0.18 but
whose correct pixel-space EAR is 0.24. Both implementations reproduce expected values to
an absolute tolerance of `1e-12` for the deterministic fixture inputs.

The landmark indices remain pinned by
`shared/contracts/landmarks-v1.json`. Kotlin contract tests fail if the
implementation indices drift from that file.

## Physical-device validation

The original Android `0.4.0` observations below were calculated directly in
normalized coordinates and are retained only as defect history:

- EAR `0.209` (`L 0.211`, `R 0.206`) and MOR `0.006`
- EAR `0.212` (`L 0.215`, `R 0.209`) and MOR `0.005`
- approximately 18–19 analyzed FPS during these observations

Android `0.7.1` corrects that geometry. On the same Samsung Galaxy A33
(`SM-A336B`), visibly open eyes measured average EAR `0.258` (`L 0.257`,
`R 0.258`), closure duration `0.00 s`, PERCLOS `0.05`, drowsiness score `0.0`,
risk `NORMAL`, and alert L0. These sample values are environmental observations,
not universal expected values or calibrated driver thresholds.

## Scope and limitations

Displayed values are raw per-frame observations. They are not safety alerts or
medical conclusions. Thresholds from `behavior-v1.json` are intentionally not
applied in this milestone. Glasses, occlusion, lighting, camera placement,
motion blur, facial geometry, and landmark noise can change EAR and MOR.

No images, video, or landmark arrays are saved or uploaded.
