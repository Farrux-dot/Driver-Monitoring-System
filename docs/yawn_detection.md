# Phase 5: Mouth opening and yawn observations

## Mouth Opening Ratio (MOR)

The mouth-opening ratio divides vertical lip separation by mouth width:

```text
MOR = distance(upper_lip_center, lower_lip_center) / distance(mouth_corners)
```

This normalization reduces sensitivity to face size in the image. The current
prototype uses MediaPipe landmarks 13 and 14 for the inner upper/lower lip
centres, and 61 and 291 for the mouth corners.

As with EAR, X/Y differences are scaled by upright image width/height before
distance is calculated. This avoids orientation-dependent MOR values.

## Temporal guard

A single open-mouth frame is not treated as a yawn. The tracker records a yawn
observation only after the mouth remains open beyond the configured minimum
duration. Speaking, laughing, eating, camera pose, and occlusion can still
produce false observations, so this feature is not evidence of fatigue or a
medical condition by itself.
