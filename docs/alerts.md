# Phase 9: Alert policy

The alert manager is separated from risk assessment. The risk engine explains
what it observed; the alert policy decides when an observation should produce
visual or audio feedback.

| Level | Condition | Output |
| --- | --- | --- |
| 0 | `NORMAL` or `MONITORING_LIMITED` | No alert |
| 1 | Active `DROWSY`, `DISTRACTED`, or `FACE_NOT_DETECTED` risk | Visual warning |
| 2 | The same risk persists for 3 seconds | Visual warning plus audio request |
| 3 | `HIGH_RISK` | Immediate persistent visual warning plus audio request |

Audio requests are rate-limited to one every 10 seconds, except when risk
escalates to a higher level. The included Windows audio adapter uses a system
notification sound; it is a prototype output and should not be relied upon as a
safety-critical warning device.
