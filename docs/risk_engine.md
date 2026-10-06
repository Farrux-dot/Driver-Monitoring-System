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

Sustained mouth opening is supporting context only; on its own it does not
trigger `DROWSY`. This prototype is not an automotive-certified safety system.

The 10-second continuous-looking-away threshold is a deliberately conservative
prototype choice because this system uses head orientation rather than verified
eye gaze. It remains a configurable value requiring validation.
