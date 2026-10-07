# Phase 7: Temporal distraction observations

## Signals used

The prototype considers two observable, camera-based signals: head orientation
outside a provisional forward range and no detected face for a sustained interval.
It allows a five-second grace period before reporting `LOOKING_AWAY`, so brief
mirror/dashboard glances are not treated as a distraction observation. Face
absence continues to use a separate two-second threshold so actual loss of the
driver from the camera view is reported sooner.

## Not gaze tracking

This phase does **not** estimate eye gaze. Head orientation is not proof of
where someone is looking, and neither it nor face absence establishes that the
driver is distracted. The thresholds in `configs/distraction_observation.yaml`
are starting points that require validation and calibration.
