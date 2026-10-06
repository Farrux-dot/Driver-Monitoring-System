# Alert pipeline timing trace

Run the Phase 9 alert preview with `--trace-timing` to log four transition
stages to the terminal:

- `raw_detected`
- `persistence_timer_started`
- `risk_state_transition`
- `audio_alert_emitted`

Each entry includes the monotonic timestamp and elapsed time since the oldest
currently active raw condition. The trace is diagnostic only and does not alter
any alert thresholds or outputs.
