# Phase 6: Head pose estimation

## Method

The prototype maps six 2D facial landmarks to an approximate generic 3D face
model, then uses OpenCV's Perspective-n-Point (`solvePnP`) algorithm to estimate
rotation. The generic model follows OpenCV's camera convention: X right, Y down,
and Z forward. The nose is therefore closer to the camera than the eyes, mouth,
and chin, which have greater positive Z values. This alignment is essential:
inverted Y or Z coordinates can make a forward-facing head appear rotated by
approximately 180 degrees. It reports canonical Euler angles in degrees:

- **yaw**: left/right head rotation;
- **pitch**: up/down head rotation; and
- **roll**: sideways head tilt.

## Interpretation limits

The `approximately forward` display is a geometry check, not proof that a
driver is watching the road. The signs and absolute angle values depend on
camera position and preview mirroring. Glasses, occlusion, fast motion, and a
poorly positioned camera reduce accuracy. Thresholds live in
`configs/head_pose.yaml` and must be calibrated with representative recordings.
