# Phase 3: Eye openness and closure timing

## Eye Aspect Ratio (EAR)

EAR approximates eye openness from six eye-contour landmarks:

```text
EAR = (distance(p2, p6) + distance(p3, p5)) / (2 * distance(p1, p4))
```

A lower EAR usually indicates a more closed eye. The calculation is normalized
by eye width, making it less sensitive to face size in the image than raw pixel
distances.

MediaPipe supplies X and Y normalized by image width and height respectively.
The implementation restores pixel geometry before calculating distance: X is
scaled by upright image width and Y by upright image height. Calculating EAR
directly from normalized X/Y distorts it whenever the image is not square.

## Initial thresholds

`configs/eye_detection.yaml` records the starting values used for development.
They are deliberately configuration, not hidden constants:

- `0.21`: initial closed-eye EAR threshold.
- `0.05 s`: shortest closure that can count as a blink.
- `0.80 s`: duration treated as a prolonged closure observation.

They must be calibrated against recordings from the target camera placement,
lighting, and drivers. Glasses, eye shape, pose, landmark noise, and camera
angle can all change EAR. A prolonged-closure observation is not a diagnosis of
fatigue, impairment, or a medical condition.
