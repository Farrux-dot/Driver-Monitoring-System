# Phase 8: Prototype risk engine

The risk engine combines observations that have already passed their own
temporal guards. It does not turn individual raw frames directly into risk.

| Priority | Risk level | Rule |
| --- | --- | --- |
| 1 | `FACE_NOT_DETECTED` | Sustained face absence |
| 2 | `HIGH_RISK` | High drowsiness, elevated drowsiness plus looking away, or continuous `LOOKING_AWAY` for 10 seconds |
| 3 | `DROWSY` | Elevated drowsiness observation |
| 4 | `DISTRACTED` | Sustained looking-away observation |
| 5 | `MONITORING_LIMITED` | Insufficient drowsiness data, temporary face loss, or pose unavailable |
| 6 | `NORMAL` | No duration-qualified observation is active |

After a current prolonged closure activates `HIGH_RISK`, valid continuously
open eyes must be observed for one configurable second before acute high risk
is cleared. Rolling PERCLOS is not reset. If it remains elevated, the analytical
risk becomes `DROWSY` with reason `historical_perclos_evidence`, but that
historical-only state does not keep an active audio/vibration warning running.
It remains `DROWSY` for a configurable two-second recovery hold, then current
risk returns to `NORMAL` even though the rolling PERCLOS diagnostic continues
to decay naturally. A current yawn, looking-away condition, or new prolonged
closure remains able to produce a new active warning.

Sustained mouth opening is supporting context only; on its own it does not
trigger `DROWSY`. This prototype is not an automotive-certified safety system.

The 10-second continuous-looking-away threshold is a deliberately conservative
prototype choice because this system uses head orientation rather than verified
eye gaze. It remains a configurable value requiring validation.
