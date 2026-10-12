# Android Milestone 2: Repository and contracts

This milestone prevents Desktop and Android behavior from drifting before any
camera or vision code is ported. It adds a pure Kotlin core module and shared,
versioned files that are tested by both platforms.

## Repository layout

```text
android/
├── app/                         # minimal Compose host from Milestone 1
└── dms-core/                    # pure Kotlin contracts and future algorithms
shared/
├── contracts/                   # schema, thresholds, enums, landmarks, units
└── fixtures/                    # deterministic cross-platform examples
```

`dms-core` has no Android framework, CameraX, MediaPipe, OpenCV, or UI
dependency. This keeps future feature calculations and temporal state machines
unit-testable on the JVM.

## Versioned sources of truth

- Contract version: `1.0.0`
- Configuration version: `desktop_rules_1.0.0`
- Canonical record schema: `shared/contracts/dms-observation-v1.schema.json`
- Session-start schema: `shared/contracts/dms-session-start-v1.schema.json`
- Approved Desktop behavior: `shared/contracts/behavior-v1.json`
- Landmark and head-pose mapping: `shared/contracts/landmarks-v1.json`

The behavior contract records the currently validated Desktop thresholds. Tests
compare it with every relevant configuration file, so changing a threshold in
only one place fails the parity suite rather than silently changing one
platform.

## Shared fixtures

`facial_feature_geometry_v1.json` supplies deterministic landmark geometries
and expected left/right/average EAR plus MOR values. Desktop Python and Android
Kotlin execute their implementations against those same cases.
`eye_closure_timeline_v1.json` covers a valid blink, prolonged closure,
reopening, and unavailable landmarks. `attention_timeline_v1.json` covers
forward pose, the five-second looking-away boundary, recovery, the two-second
face-absence boundary, and unavailable pose. `head_pose_projection_v1.json`
contains known synthetic forward, yaw, pitch, and roll projections of the
shared 3D face model. Both OpenCV implementations must recover those poses with
the same Euler convention. `canonical_observation_v1.json` demonstrates all
required observation fields and null handling. The session-start fixture locks
identity, device, camera, and model metadata before logging is implemented.

Python tests execute the existing Desktop trackers against the timelines and
the Desktop geometry functions against the facial-feature cases. Kotlin tests
verify the same contracts and reproduce the EAR/MOR expected values
numerically. Milestones 6 and 7 now execute the eye, yawn, PERCLOS, attention,
and head-pose fixtures from pure Kotlin tests. The Android instrumentation suite
also runs the head-pose fixture through native OpenCV on a physical device.
Milestone 8 adds `drowsiness_scoring_v1.json`, `risk_cases_v1.json`, and
`alert_timeline_v1.json`; Desktop Python and Android Kotlin execute the same
score, precedence, reason-code, escalation, cooldown, and retention cases.

## Compatibility decisions

- UTC ISO-8601 timestamps are separate from monotonic elapsed time.
- Units are encoded in canonical field names and documented in the contract.
- Unavailable measurements are `null`, never zero.
- Analysis coordinates are upright and unmirrored; front-camera mirroring is a
  preview-only transform.
- Head pose uses OpenCV camera axes X right, Y down, Z forward and canonical
  Euler angles in `[-180, 180)`.
- Rule-engine output is nested and explicitly not an ML ground-truth label.
- Existing Desktop JSONL output remains unchanged. Android Milestone 9 writes
  the canonical v1 session-start and observation records directly, using the
  documented mapping when Desktop and Android datasets are analyzed together.
- At Milestone 2 the Android MediaPipe model asset was intentionally left
  unpinned. Milestone 4 now records its immutable source, version, license,
  byte size, SHA-256 checksum, and Tasks Vision dependency in
  `shared/contracts/landmarks-v1.json`.

## Verification

From the repository root:

```powershell
.\.venv\Scripts\python.exe -m pytest
cd android
.\gradlew.bat :dms-core:test testDebugUnitTest assembleDebug
```

## Scope boundary

No CameraX, MediaPipe, camera permission, landmark inference, monitoring logic,
Android alert behavior, or Android logging was implemented in this milestone.
The next approved milestone is CameraX preview.
