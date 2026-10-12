# Phase 9: Alert policy

The alert manager is separated from risk assessment. The risk engine explains
what it observed; the alert policy decides when an observation should produce
visual or audio feedback.

| Level | Condition | Output |
| --- | --- | --- |
| 0 | `NORMAL`, `MONITORING_LIMITED`, or historical-only PERCLOS recovery | No active alert |
| 1 | Active `DROWSY`, `DISTRACTED`, or `FACE_NOT_DETECTED` risk | Visual warning |
| 2 | The same risk persists for 3 seconds | Visual warning plus audio request |
| 3 | `HIGH_RISK` | Immediate persistent visual warning plus audio request |

Level 2 audio requests are rate-limited to one every 10 seconds. Level 3
(`HIGH_RISK`) requests use a separate 4-second cooldown. Any escalation to a
higher level can request audio immediately. The included Windows audio adapter
uses a system notification sound; it is a prototype output and should not be
relied upon as a safety-critical warning device.

When a current L2/L3 condition de-escalates, the alert decision explicitly
requests cancellation of any in-progress tone or vibration. This device-output
state is independent of the two-second retained visual history. Therefore a
cleared L3 may remain readable as a recent event without reporting an active
warning or repeatedly operating the device outputs.
