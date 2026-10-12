# Android Milestone 8: drowsiness recovery diagnostic

## Root cause

Eye reopening correctly reset current closure to zero, but the scorer still
assigned up to 70 points from rolling PERCLOS alone. The high-state boundary is
65, so a high historical PERCLOS value continued to return `HIGH` after the
eyes were open. The risk engine consequently continued to emit
`high_drowsiness`; the alert manager was behaving correctly for that incorrect
current-risk interpretation.

With a long closure inside the 60-second window, natural PERCLOS decay could
keep L3 active for tens of seconds. Resetting PERCLOS on reopening would hide
valid history and was rejected.

## Recovery policy

The pipeline now keeps five states separate:

1. `currentProlongedClosure` represents current acute eye evidence.
2. `historicalPerclosState` preserves rolling PERCLOS severity.
3. `RiskAssessment` reports current overall risk and whether active warning
   output is required.
4. `AlertDecision.cancelActiveOutput` stops an in-progress tone/vibration on
   de-escalation.
5. `VisualAlertLatch` independently retains the cleared warning for two
   seconds.

After acute HIGH/L3, continuously valid open eyes are required for
`confirmed_open_recovery_seconds` (default `1.0`). During confirmation, HIGH/L3
continues so a single noisy open frame cannot clear the event. Missing eye
observations restart confirmation. At confirmation:

- the current closure remains zero;
- PERCLOS and its 60-second history remain unchanged;
- historical high PERCLOS is capped to analytical `ELEVATED`/`DROWSY` while
  this explicit post-event recovery mode remains active;
- reason code becomes `historical_perclos_evidence`;
- active alert becomes L0 and device output is canceled;
- the prior visual warning remains as cleared history for the configured
  two-second visual hold.
- historical-only current risk returns from `DROWSY` to `NORMAL` after the
  configurable two-second historical-risk hold, while PERCLOS remains intact.

Therefore, with default settings, persistent L3 and device output clear 1.0
second after the first continuously valid OPEN observation. Historical-only
`DROWSY` risk and the retained L3 visual history both clear 2.0 seconds later,
or 3.0 seconds after reopening in total. At discrete camera rates, detection
can add at most approximately one analyzed-frame interval.

A new prolonged closure exits recovery and becomes immediately eligible for a
new active warning. Outside post-event recovery, elevated PERCLOS without a
current prolonged closure is marked `PERCLOS_ONLY`: it remains visible as a
fatigue metric and can support corroborating current evidence such as a
sustained yawn, but it cannot by itself claim a current acute closure or L3.
This prevents repeated normal blinks from being interpreted as continuous
closure without erasing or artificially reducing any PERCLOS sample.
