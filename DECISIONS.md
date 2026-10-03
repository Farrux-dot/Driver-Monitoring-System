# Decision Record

This file records decisions that shape the project. A decision can be **decided**, **provisional**, or **open**. Provisional decisions are working assumptions and must be revisited before they guide implementation.

## 2026-10-03 — Project purpose

- **Status:** Decided
- **Decision:** Treat the Driver Monitoring System as an educational and research project.
- **Rationale:** This keeps the initial scope focused on learning, evidence, and responsible documentation rather than unsupported real-world deployment.
- **Alternatives considered:** Building a commercial or vehicle-integrated product. This is not selected because it would require a much broader safety, legal, validation, and operational program.

## 2026-10-03 — Safety boundary

- **Status:** Decided
- **Decision:** Do not position the project as a safety-certified driver-assistance system, vehicle-control system, medical tool, or decision-making system for employers, insurers, or authorities.
- **Rationale:** A research prototype cannot establish those high-stakes claims without extensive evidence, validation, and governance.
- **Alternatives considered:** Presenting alerts as authoritative safety judgments. Rejected because visual estimates can be wrong or unavailable.

## 2026-10-03 — Initial system scope

- **Status:** Provisional
- **Decision:** Future work should begin with a narrow set of visually observable states, rather than attempting to infer emotion, intent, medical status, or identity.
- **Rationale:** Observable states are easier to define, label, evaluate, and communicate honestly.
- **Alternatives considered:** Broad fatigue, impairment, emotion, identity, or attention claims. Deferred or excluded pending a future scope review.

## 2026-10-03 — Data handling approach

- **Status:** Provisional
- **Decision:** Future data must have documented consent or licensing, known provenance, minimized retention, and controlled access.
- **Rationale:** In-cabin imagery may contain sensitive personal data.
- **Alternatives considered:** Using unverified web-sourced images or undocumented recordings. Not selected because provenance and permissions would be unclear.

## 2026-10-03 — First research task

- **Status:** Open
- **Decision needed:** Choose the first task and label set, for example face visibility, head orientation, eye closure, or a different narrowly defined observable signal.
- **Why it matters:** It determines data needs, annotation rules, model approach, metrics, and acceptable claims.
- **Options to consider:** Start with one signal for a small, measurable baseline; or define several signals together, which increases complexity and data requirements.

## 2026-10-03 — Execution environment

- **Status:** Open
- **Decision needed:** Decide whether the first prototype, if approved, is strictly offline on saved media or may later include a local demonstration interface.
- **Why it matters:** This affects privacy controls, latency requirements, user-interface design, and testing.
- **Options to consider:** Offline-only research workflow (simplest); local demo after evaluation; real-time or vehicle use (out of current scope).

## 2026-10-03 — Evaluation standard

- **Status:** Open
- **Decision needed:** Define the intended operating conditions, evaluation dataset rules, metrics, and research success thresholds before implementation.
- **Why it matters:** It prevents misleading results and makes experiments reproducible.
- **Options to consider:** A minimal baseline evaluation; a more rigorous held-out evaluation with condition-specific error analysis; no threshold until a data plan is selected.

## 2026-10-03 — Technology stack

- **Status:** Open
- **Decision needed:** Select languages, libraries, and hardware assumptions only after the research task and data plan are defined.
- **Rationale:** Choosing tools before requirements risks unnecessary dependencies and an unsuitable design.
- **Alternatives considered:** Selecting a stack immediately. Deferred intentionally during V0.
