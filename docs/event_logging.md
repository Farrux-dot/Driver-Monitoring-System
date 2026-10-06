# Phase 10: Structured event logging

The alert preview can write derived monitoring observations as JSON Lines (JSONL):
one JSON object per line. This is an opt-in diagnostic and dataset-collection aid;
it does not record video frames, facial-landmark coordinates, names, or identities.

## Modes

With `--event-log`, the preview writes an event when a meaningful observable
state changes (eye, mouth, attention, drowsiness, risk, or alert level), and
whenever an audio alert is requested. This keeps normal diagnostic logs compact.

Add `--log-every-frame` only for an explicitly consented, labeled data-collection
session. It retains the derived feature stream needed for later model evaluation,
but labels must be collected independently and splits must remain subject/session
aware to prevent leakage.

## Schema

Each event includes an ISO-8601 UTC `timestamp`, `event_type`, and the requested
derived fields: `eye_state`, `eye_closure_duration_seconds`, `blink_count`,
`perclos`, `mouth_state`, `yawn_count`, head yaw/pitch/roll, `attention_state`,
`drowsiness_score`, `risk_level`, and alert fields. Values that cannot be
estimated are JSON `null`, never substituted with zero.

`risk_reasons` and `drowsiness_state` provide context for later analysis.
The logs describe observable prototype signals; they do not establish fatigue,
impairment, intoxication, or a medical condition.

## Example

```json
{"alert_level": 1, "attention_state": "looking_away", "event_type": "state_change", "risk_level": "distracted", "timestamp": "2026-10-06T12:00:00+00:00"}
```

Store logs securely, obtain appropriate consent, and define retention/deletion
procedures before collecting real driver data. The `logs/` directory is ignored
by Git so captured local data is not accidentally committed.
