# Shared DMS contracts

Contract version `1.0.0` freezes cross-platform meanings before Desktop
algorithms are reimplemented in Kotlin. These files define data semantics; they
do not claim safety certification, impairment, intoxication, or a medical
diagnosis.

## Files

- `dms-observation-v1.schema.json` defines one canonical derived observation.
- `dms-session-start-v1.schema.json` defines metadata written before any
  observations in a session.
- `behavior-v1.json` pins the currently approved Desktop thresholds, enum
  values, timing rules, and configuration version.
- `landmarks-v1.json` pins landmark indices, geometry, analysis coordinates,
  pixel-aspect-corrected distance space, the 3D face model, and Euler-angle
  convention.
- `../fixtures/` contains deterministic time-series, facial-feature geometry,
  and observation examples consumed by Python and Kotlin tests. The same
  `facial_feature_geometry_v1.json` cases execute the Desktop and Android EAR
  and MOR formulas independently.
  `eye_closure_timeline_v1.json`, `yawn_timeline_v1.json`, and
  `perclos_timeline_v1.json` execute the Desktop and Android temporal rules
  independently against identical elapsed-time samples.
  `head_pose_projection_v1.json` projects the shared 3D face model into known
  synthetic poses so Desktop OpenCV and Android OpenCV must recover the same
  forward, yaw, pitch, and roll conventions.
  `drowsiness_scoring_v1.json`, `drowsiness_recovery_timeline_v1.json`,
  `risk_cases_v1.json`, and
  `alert_timeline_v1.json` freeze scoring, risk precedence/reason codes, alert
  escalation, recovery, cooldowns, duplicate suppression, active-output
  cancellation, and visual-warning retention.

## Time and null rules

- `timestamp_utc` is ISO 8601 UTC and ends in `Z`.
- `elapsed_ms`, `frame_timestamp_ms`, persistence, grace, and cooldown logic
  use a monotonic clock. They never use wall-clock differences.
- Durations ending in `_s` are seconds; `_ms` are milliseconds; `_deg` are
  degrees. EAR, MOR, PERCLOS, and validity coverage are unitless.
- An unavailable measurement is JSON `null`. Zero is a real measurement and
  must not be used as an unavailable-data substitute.
- Counters are cumulative within one session and reset when a session starts.

## Identity and records

`subject_id` and `session_id` are pseudonymous identifiers, not driver names.
They use letters, numbers, underscores, or hyphens. A session file will contain
one schema-valid session-start record before observations when cross-platform
logging is implemented in the logging milestone.

## Rule output is not a label

Everything inside `rule_engine_output` is a deterministic prototype prediction.
It must never be used as an ML ground-truth label. Future human annotations must
be stored separately with their taxonomy, annotator or process, confidence, and
provenance.

## Legacy Desktop mapping

The existing Desktop JSONL writer remains unchanged in this milestone. Future
logging migration must use this explicit mapping instead of silently renaming
historical data:

| Legacy Desktop field | Canonical v1 field |
| --- | --- |
| `timestamp` | `timestamp_utc` |
| `eye_closure_duration_seconds` | `eye.eye_closure_duration_s` |
| `perclos` | `eye.perclos` |
| `head_yaw_degrees` | `head_attention.head_yaw_deg` |
| `head_pitch_degrees` | `head_attention.head_pitch_deg` |
| `head_roll_degrees` | `head_attention.head_roll_deg` |
| `attention_state` | `head_attention.attention_state` |
| `drowsiness_score` | `rule_engine_output.drowsiness_score` |
| `drowsiness_state` | `rule_engine_output.drowsiness_state` |
| `risk_level` | `rule_engine_output.risk_state` |
| `risk_reasons` | `rule_engine_output.risk_reasons` |
| `alert_level` | `rule_engine_output.alert_level` |

Legacy `event_type` values `visual_alert` and `audio_alert` migrate to canonical
`event_type=alert_event` with `rule_engine_output.alert_event` set to `visual`
or `audio`. Historical files are not rewritten.

Schema evolution must be additive within a major version. A breaking change to
meaning, units, required fields, or enum values requires a new major contract
version and explicit migration documentation.
