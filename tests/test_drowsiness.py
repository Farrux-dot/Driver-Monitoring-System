"""Unit tests for rolling, time-weighted PERCLOS observations."""

import pytest

from dms.features.eye_analysis import EyeClosureStatus, EyeState
from dms.monitoring.drowsiness import DrowsinessMonitor, DrowsinessState


def _status(
    eye_state: EyeState,
    closure_seconds: float = 0.0,
    *,
    prolonged: bool = False,
) -> EyeClosureStatus:
    return EyeClosureStatus(eye_state, closure_seconds, 0, None, prolonged)


def test_monitor_waits_for_enough_observable_time() -> None:
    monitor = DrowsinessMonitor(perclos_window_seconds=10, minimum_observed_seconds=5)

    observation = monitor.update(_status(EyeState.OPEN), 0.0)

    assert observation.state is DrowsinessState.INSUFFICIENT_DATA
    assert observation.score is None


def test_monitor_calculates_time_weighted_perclos_and_high_state() -> None:
    monitor = DrowsinessMonitor(perclos_window_seconds=10, minimum_observed_seconds=5,
                                elevated_perclos_threshold=0.25, high_perclos_threshold=0.40,
                                prolonged_closure_reference_seconds=2.0,
                                elevated_score_threshold=35, high_score_threshold=65)
    monitor.update(_status(EyeState.OPEN), 0.0)
    monitor.update(_status(EyeState.CLOSED, 1.0), 2.0)
    observation = monitor.update(_status(EyeState.CLOSED, 5.0, prolonged=True), 6.0)

    assert observation.observed_seconds == pytest.approx(6.0)
    assert observation.perclos == pytest.approx(4 / 6)
    assert observation.state is DrowsinessState.HIGH
    assert observation.score == pytest.approx(100.0)


def test_monitor_excludes_unknown_intervals_from_perclos() -> None:
    monitor = DrowsinessMonitor(perclos_window_seconds=10, minimum_observed_seconds=2)
    monitor.update(_status(EyeState.OPEN), 0.0)
    monitor.update(_status(EyeState.UNKNOWN), 2.0)
    observation = monitor.update(_status(EyeState.CLOSED, 2.0), 5.0)

    assert observation.observed_seconds == pytest.approx(2.0)
    assert observation.coverage == pytest.approx(0.2)
    assert observation.perclos == pytest.approx(0.0)


def test_monitor_rejects_non_monotonic_timestamps() -> None:
    monitor = DrowsinessMonitor()
    monitor.update(_status(EyeState.OPEN), 2.0)

    with pytest.raises(ValueError, match="monotonic"):
        monitor.update(_status(EyeState.OPEN), 1.0)
