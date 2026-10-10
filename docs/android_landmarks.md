# Android Milestone 4: MediaPipe facial landmarks

This milestone adds on-device facial-landmark inference to the validated
CameraX pipeline. The green points are diagnostic model output only. They do not
classify eye state, yawning, head pose, distraction, fatigue, impairment, or
risk.

## Runtime pipeline

```text
CameraX front camera
    ├── Preview → mirrored PreviewView
    └── RGBA ImageAnalysis → background executor
                              ↓
                     MediaPipe Face Landmarker
                              ↓
                   upright/unmirrored landmarks
                              ↓
                 CameraX coordinate transform
                              ↓
                     Compose diagnostic dots
```

The processor uses MediaPipe `VIDEO` mode with one face. Inference is
synchronous on CameraX's dedicated analysis executor, never on the Compose UI
thread. `STRATEGY_KEEP_ONLY_LATEST` means old camera frames are discarded when
inference is busy. MediaPipe video mode retains tracking between ordered frames,
which reduces the need to rerun face detection for every image.

Configuration for this diagnostic milestone:

- CPU delegate
- one face
- face-detection confidence: `0.5`
- face-presence confidence: `0.5`
- tracking confidence: `0.5`
- blendshapes disabled
- facial transformation matrices disabled

These are model acceptance thresholds, not DMS alert thresholds.

## Coordinate contract

CameraX's rotation is physically applied to a temporary inference bitmap before
it enters MediaPipe. This is intentional: Face Landmarker returns coordinates
in the unrotated input-image coordinate system even if rotation is supplied as
processing metadata. Materializing the rotation makes the model's normalized
output genuinely correspond to the upright analysis image. The stored analysis
coordinates are not horizontally mirrored:

- x increases to the right
- y increases downward
- x and y are normalized to the image
- preview mirroring does not change analysis meaning

Preview and analysis are bound in one CameraX `UseCaseGroup` with the same
`ViewPort`. For drawing only, normalized landmark coordinates are converted to
upright analysis pixels, then CameraX's `ImageProxyTransformFactory`,
`CoordinateTransform`, and `PreviewView.outputTransform` map them onto the
actual preview. That transform accounts for the device-specific crop,
rotation, scaling, and front-camera mirroring. It replaces the original manual
`FILL_CENTER` approximation. A follow-up physical-device defect also exposed
that rotation metadata alone did not rotate Face Landmarker result coordinates;
the inference bitmap is now rotated first rather than stretching raw 960×720
coordinates into an upright 720×960 frame. Analysis coordinates remain
unmirrored so future anatomical left/right eye calculations stay consistent
with `shared/contracts/landmarks-v1.json`.

## Pinned dependencies and model

- MediaPipe library: `com.google.mediapipe:tasks-vision:1.1.0`
- Model: `face_landmarker/face_landmarker/float16/1`
- App asset: `android/app/src/main/assets/face_landmarker.task`
- Size: `3,758,596` bytes
- SHA-256:
  `64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff`
- License: Apache License 2.0, recorded from the official Face Mesh V2 model
  card

The source URL and metadata are versioned in both
`shared/contracts/landmarks-v1.json` and the adjacent asset metadata file. A
Python parity test recalculates the size and digest so accidental model
replacement fails the test suite.

## Physical-device validation

Samsung Galaxy A33 (`SM-A336B`) validation produced:

- front camera active
- one detected face
- 478 landmarks
- approximately 8–24 analyzed frames per second across repeated samples
- approximately 28–145 ms MediaPipe inference latency across repeated samples
- camera released after backgrounding
- landmark inference resumed after foregrounding
- the corrected APK uses a shared CameraX `ViewPort` and starts without a
  coordinate-transform or application crash error
- the driver confirmed that the corrected points follow the eyes, nose, mouth,
  chin, and face boundary on the physical device

The large performance range likely reflects warm-up and/or device thermal or
power state, but that cause has not yet been isolated. Performance values are
observations from one device and environment, not a guarantee. Overlay
alignment was visually confirmed by the driver on the physical device;
automated validation intentionally does not capture or store screenshots of
the driver-facing camera.

The universal debug APK is approximately 83 MB because it includes the model,
MediaPipe native libraries, and debug packaging. ABI/app-bundle size
optimization is deferred until the feature pipeline is stable.

## Limitations and safety

The official model card states that the model is not intended for human
life-critical decisions. Landmark quality can degrade with poor lighting,
occlusion, sunglasses, extreme head rotation, partial faces, motion blur,
camera placement, or large distance from the camera. A detected face or
landmark geometry does not establish identity, attention, fatigue,
intoxication, impairment, or a medical condition.

No image or video is saved or uploaded by this milestone. MediaPipe runs on the
device. Transitive `INTERNET` and `ACCESS_NETWORK_STATE` permissions are removed
during manifest merging, and the built APK is audited to confirm that only
camera access remains. No rule-engine output is produced, and diagnostic
detections must not be treated as ML ground-truth labels.
