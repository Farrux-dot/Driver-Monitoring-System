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

- anatomical left: `33, 160, 158, 133, 153, 144`
- anatomical right: `362, 385, 387, 263, 373, 380`
- aggregate EAR: arithmetic mean of left and right EAR

## Mouth Opening Ratio

Android uses the Desktop MOR definition:

```text
MOR = distance(upper lip 13, lower lip 14)
      / distance(left corner 61, right corner 291)
```

EAR and MOR are unitless. Z is deliberately excluded, matching Desktop.
Overlapping eye corners, overlapping mouth corners, or missing required
landmarks produce an unavailable measurement rather than zero.

## Numerical parity

`shared/fixtures/facial_feature_geometry_v1.json` is consumed independently by
Python and Kotlin tests. It includes symmetric and asymmetric eye geometries
and two mouth openings. Both implementations must reproduce expected values to
an absolute tolerance of `1e-12` for the deterministic fixture inputs.

The landmark indices remain pinned by
`shared/contracts/landmarks-v1.json`. Kotlin contract tests fail if the
implementation indices drift from that file.

## Physical-device validation

Android app `0.4.0` was installed on a Samsung Galaxy A33 (`SM-A336B`). With one
face and 478 landmarks available, two successive UI inspections reported:

- EAR `0.209` (`L 0.211`, `R 0.206`) and MOR `0.006`
- EAR `0.212` (`L 0.215`, `R 0.209`) and MOR `0.005`
- approximately 18–19 analyzed FPS during these observations

The changing finite measurements confirm that CameraX, MediaPipe, pure Kotlin
geometry, state publication, and Compose rendering are connected on the
physical device. No feature-extraction, preview-alignment, or application crash
error was observed. These sample values are environmental observations, not
universal expected values or calibrated driver thresholds.

## Scope and limitations

Displayed values are raw per-frame observations. They are not safety alerts or
medical conclusions. Thresholds from `behavior-v1.json` are intentionally not
applied in this milestone. Glasses, occlusion, lighting, camera placement,
motion blur, facial geometry, and landmark noise can change EAR and MOR.

No images, video, or landmark arrays are saved or uploaded.
