# Phase 6: Head pose estimation

## Method

The prototype maps six 2D facial landmarks to an approximate generic 3D face
model, then uses OpenCV's Perspective-n-Point (`solvePnP`) algorithm to estimate
rotation. It reports Euler angles in degrees:

- **yaw**: left/right head rotation;
- **pitch**: up/down head rotation; and
- **roll**: sideways head tilt.

## Interpretation limits

The `approximately forward` display is a geometry check, not proof that a
driver is watching the road. The signs and absolute angle values depend on
camera position and preview mirroring. Glasses, occlusion, fast motion, and a
poorly positioned camera reduce accuracy. Thresholds live in
`configs/head_pose.yaml` and must be calibrated with representative recordings.
