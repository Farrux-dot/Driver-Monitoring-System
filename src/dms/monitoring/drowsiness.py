"""Explainable temporal eye-closure observations for Phase 4."""

from __future__ import annotations

from collections import deque
from dataclasses import dataclass
from enum import Enum

from dms.features.eye_analysis import EyeClosureStatus, EyeState


class DrowsinessState(str, Enum):
    """Prototype observation states, not clinical or safety diagnoses."""

    INSUFFICIENT_DATA = "insufficient_data"
    NORMAL = "normal"
    ELEVATED = "elevated"
    HIGH = "high"


class DrowsinessRecoveryPhase(str, Enum):
    """Relationship between current eye evidence and rolling PERCLOS history."""

    NONE = "none"
    CONFIRMING_OPEN = "confirming_open"
    PERCLOS_ONLY = "perclos_only"
    HISTORICAL_PERCLOS_ONLY = "historical_perclos_only"


@dataclass(frozen=True)
class DrowsinessObservation:
    """Explainable rolling eye-closure observations and data coverage."""

    state: DrowsinessState
    score: float | None
    perclos: float | None
    observed_seconds: float
    coverage: float
    current_closure_seconds: float
    current_prolonged_closure: bool = False
    historical_perclos_state: DrowsinessState = DrowsinessState.NORMAL
    recovery_phase: DrowsinessRecoveryPhase = DrowsinessRecoveryPhase.NONE
    confirmed_open_seconds: float = 0.0
    historical_recovery_seconds: float = 0.0


@dataclass(frozen=True)
class _EyeSample:
    timestamp_seconds: float
    eye_state: EyeState


class DrowsinessMonitor:
    """Calculate a rolling, time-weighted PERCLOS observation score."""

    def __init__(
        self,
        *,
        perclos_window_seconds: float = 60.0,
        minimum_observed_seconds: float = 15.0,
        elevated_perclos_threshold: float = 0.25,
        high_perclos_threshold: float = 0.40,
        prolonged_closure_reference_seconds: float = 1.50,
        elevated_score_threshold: float = 35.0,
        high_score_threshold: float = 65.0,
        confirmed_open_recovery_seconds: float = 1.0,
    ) -> None:
        if perclos_window_seconds <= 0:
            raise ValueError("perclos_window_seconds must be positive.")
        if not 0 < minimum_observed_seconds <= perclos_window_seconds:
            raise ValueError("minimum_observed_seconds must be within the PERCLOS window.")
        if not 0 <= elevated_perclos_threshold < high_perclos_threshold <= 1:
            raise ValueError("PERCLOS thresholds must satisfy 0 <= elevated < high <= 1.")
        if prolonged_closure_reference_seconds <= 0:
            raise ValueError("prolonged_closure_reference_seconds must be positive.")
        if not 0 <= elevated_score_threshold < high_score_threshold <= 100:
            raise ValueError("Score thresholds must satisfy 0 <= elevated < high <= 100.")
        if confirmed_open_recovery_seconds <= 0:
            raise ValueError("confirmed_open_recovery_seconds must be positive.")
        self._perclos_window_seconds = perclos_window_seconds
        self._minimum_observed_seconds = minimum_observed_seconds
        self._elevated_perclos_threshold = elevated_perclos_threshold
        self._high_perclos_threshold = high_perclos_threshold
        self._prolonged_closure_reference_seconds = prolonged_closure_reference_seconds
        self._elevated_score_threshold = elevated_score_threshold
        self._high_score_threshold = high_score_threshold
        self._confirmed_open_recovery_seconds = confirmed_open_recovery_seconds
        self._samples: deque[_EyeSample] = deque()
        self._last_timestamp: float | None = None
        self._acute_high_active = False
        self._historical_recovery_active = False
        self._historical_recovery_started_at: float | None = None
        self._open_since: float | None = None

    def update(self, eye_status: EyeClosureStatus, timestamp_seconds: float) -> DrowsinessObservation:
        """Add one eye-status sample and return the current rolling observation."""
        if self._last_timestamp is not None and timestamp_seconds < self._last_timestamp:
            raise ValueError("Timestamps must be monotonic.")
        self._last_timestamp = timestamp_seconds
        self._samples.append(_EyeSample(timestamp_seconds, eye_status.eye_state))
        self._prune(timestamp_seconds - self._perclos_window_seconds)
        observed_seconds, closed_seconds = self._time_totals(timestamp_seconds)
        coverage = observed_seconds / self._perclos_window_seconds
        if observed_seconds < self._minimum_observed_seconds:
            return DrowsinessObservation(
                DrowsinessState.INSUFFICIENT_DATA,
                None,
                None,
                observed_seconds,
                coverage,
                eye_status.eye_closure_duration_seconds,
                eye_status.prolonged_eye_closure,
            )
        perclos = closed_seconds / observed_seconds
        score = self._score(perclos, eye_status.eye_closure_duration_seconds)
        raw_state = self._state_for_score(score)
        historical_state = self._state_for_score(self._score(perclos, 0.0))
        current_prolonged = eye_status.prolonged_eye_closure

        if current_prolonged and raw_state is DrowsinessState.HIGH:
            self._acute_high_active = True
            self._historical_recovery_active = False
            self._historical_recovery_started_at = None
            self._open_since = None

        recovery_phase = DrowsinessRecoveryPhase.NONE
        confirmed_open_seconds = 0.0
        if self._acute_high_active:
            if eye_status.eye_state is EyeState.OPEN:
                if self._open_since is None:
                    self._open_since = timestamp_seconds
                confirmed_open_seconds = timestamp_seconds - self._open_since
                if confirmed_open_seconds >= self._confirmed_open_recovery_seconds:
                    self._acute_high_active = False
                    self._open_since = None
                    self._historical_recovery_active = (
                        historical_state is not DrowsinessState.NORMAL
                    )
                    self._historical_recovery_started_at = (
                        timestamp_seconds if self._historical_recovery_active else None
                    )
                    recovery_phase = self._historical_phase(historical_state)
                    state = self._cap_historical_high(raw_state)
                else:
                    recovery_phase = DrowsinessRecoveryPhase.CONFIRMING_OPEN
                    state = DrowsinessState.HIGH
            else:
                self._open_since = None
                state = DrowsinessState.HIGH
        else:
            self._open_since = None
            if (
                self._historical_recovery_active
                and historical_state is DrowsinessState.NORMAL
            ):
                self._historical_recovery_active = False
                self._historical_recovery_started_at = None
            if self._historical_recovery_active:
                recovery_phase = DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY
                state = self._cap_historical_high(raw_state)
            elif not current_prolonged and raw_state is not DrowsinessState.NORMAL:
                recovery_phase = DrowsinessRecoveryPhase.PERCLOS_ONLY
                state = self._cap_historical_high(raw_state)
            else:
                state = raw_state

        return DrowsinessObservation(
            state,
            score,
            perclos,
            observed_seconds,
            coverage,
            eye_status.eye_closure_duration_seconds,
            current_prolonged,
            historical_state,
            recovery_phase,
            confirmed_open_seconds,
            (
                timestamp_seconds - self._historical_recovery_started_at
                if self._historical_recovery_started_at is not None
                else 0.0
            ),
        )

    def _prune(self, window_start: float) -> None:
        """Keep one sample before the window to preserve interval state."""
        while len(self._samples) > 1 and self._samples[1].timestamp_seconds <= window_start:
            self._samples.popleft()

    def _time_totals(self, timestamp_seconds: float) -> tuple[float, float]:
        """Return observable and closed time inside the current rolling window."""
        window_start = timestamp_seconds - self._perclos_window_seconds
        observed_seconds = 0.0
        closed_seconds = 0.0
        samples = list(self._samples)
        final_sample = _EyeSample(timestamp_seconds, EyeState.UNKNOWN)
        for current, following in zip(samples, samples[1:] + [final_sample]):
            start = max(current.timestamp_seconds, window_start)
            duration = max(min(following.timestamp_seconds, timestamp_seconds) - start, 0.0)
            if current.eye_state is not EyeState.UNKNOWN:
                observed_seconds += duration
                if current.eye_state is EyeState.CLOSED:
                    closed_seconds += duration
        return observed_seconds, closed_seconds

    def _score(self, perclos: float, current_closure_seconds: float) -> float:
        perclos_component = self._normalize(perclos, self._elevated_perclos_threshold,
                                            self._high_perclos_threshold)
        closure_component = min(current_closure_seconds / self._prolonged_closure_reference_seconds, 1.0)
        return 100.0 * (0.7 * perclos_component + 0.3 * closure_component)

    @staticmethod
    def _normalize(value: float, lower: float, upper: float) -> float:
        return min(max((value - lower) / (upper - lower), 0.0), 1.0)

    def _state_for_score(self, score: float) -> DrowsinessState:
        if score >= self._high_score_threshold:
            return DrowsinessState.HIGH
        if score >= self._elevated_score_threshold:
            return DrowsinessState.ELEVATED
        return DrowsinessState.NORMAL

    @staticmethod
    def _cap_historical_high(state: DrowsinessState) -> DrowsinessState:
        if state is DrowsinessState.HIGH:
            return DrowsinessState.ELEVATED
        return state

    @staticmethod
    def _historical_phase(state: DrowsinessState) -> DrowsinessRecoveryPhase:
        if state is DrowsinessState.NORMAL:
            return DrowsinessRecoveryPhase.NONE
        return DrowsinessRecoveryPhase.HISTORICAL_PERCLOS_ONLY
