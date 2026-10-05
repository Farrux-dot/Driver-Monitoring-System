# Phase 4: Temporal drowsiness observations

## PERCLOS

PERCLOS is the proportion of **observable** time in a rolling window where the
eyes are classified as closed:

```text
PERCLOS = closed-observable-time / total-observable-time
```

It is time-weighted rather than frame-counted. This avoids giving equal weight
to frames that arrive at uneven intervals. Time without usable landmarks is
excluded and reported through coverage instead of being assumed open or closed.

## Prototype score

The Phase 4 score combines time-weighted PERCLOS and the current continuous
eye-closure duration. It is an explainable *observation score*, not a diagnosis,
medical assessment, or automotive safety decision. Its initial settings are in
`configs/drowsiness_observation.yaml` and need subject/session-aware calibration.

## Data-quality guard

No state is assigned until at least 15 seconds of observable eye data exists in
the rolling 60-second window. This prevents a very short or mostly unavailable
sample from appearing more certain than it is.
