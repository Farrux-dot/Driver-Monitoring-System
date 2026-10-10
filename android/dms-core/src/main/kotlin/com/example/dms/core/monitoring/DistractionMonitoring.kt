package com.example.dms.core.monitoring

import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.features.HeadPose
import com.example.dms.core.features.isApproximatelyForward

/** Desktop-parity attention thresholds for Android Milestone 7. */
data class DistractionConfig(
    val briefGlanceGraceSeconds: Double = 5.0,
    val faceAbsenceThresholdSeconds: Double = 2.0,
    val maximumYawDegrees: Double = 25.0,
    val maximumPitchDegrees: Double = 20.0,
    val maximumRollDegrees: Double = 25.0,
) {
    init {
        require(briefGlanceGraceSeconds > 0.0 && faceAbsenceThresholdSeconds > 0.0) {
            "Temporal thresholds must be positive."
        }
        require(minOf(maximumYawDegrees, maximumPitchDegrees, maximumRollDegrees) > 0.0) {
            "Forward-orientation limits must be positive."
        }
    }
}

data class DistractionObservation(
    val attentionState: AttentionState,
    val lookingAwayDurationSeconds: Double,
    val faceAbsentDurationSeconds: Double,
    val pose: HeadPose?,
)

/**
 * Smooths isolated pose/face classifications through persistence timers.
 *
 * This deliberately matches Desktop instead of adding an Android-only angle
 * filter that would create extra delay at the forward/away boundary.
 */
class DistractionTracker(
    private val config: DistractionConfig = DistractionConfig(),
) {
    private var awaySince: Double? = null
    private var faceAbsentSince: Double? = null
    private var lastTimestamp: Double? = null

    fun update(
        faceDetected: Boolean,
        pose: HeadPose?,
        timestampSeconds: Double,
    ): DistractionObservation {
        requireMonotonicDistractionTimestamp(timestampSeconds, lastTimestamp)
        lastTimestamp = timestampSeconds

        if (!faceDetected) {
            awaySince = null
            val start = faceAbsentSince ?: timestampSeconds.also { faceAbsentSince = it }
            val duration = timestampSeconds - start
            val state = if (duration >= config.faceAbsenceThresholdSeconds) {
                AttentionState.FACE_NOT_DETECTED
            } else {
                AttentionState.BRIEF_FACE_LOSS
            }
            return DistractionObservation(state, 0.0, duration, null)
        }

        faceAbsentSince = null
        if (pose == null) {
            awaySince = null
            return DistractionObservation(AttentionState.POSE_UNAVAILABLE, 0.0, 0.0, null)
        }

        if (
            isApproximatelyForward(
                pose,
                maximumYawDegrees = config.maximumYawDegrees,
                maximumPitchDegrees = config.maximumPitchDegrees,
                maximumRollDegrees = config.maximumRollDegrees,
            )
        ) {
            awaySince = null
            return DistractionObservation(AttentionState.FORWARD, 0.0, 0.0, pose)
        }

        val start = awaySince ?: timestampSeconds.also { awaySince = it }
        val duration = timestampSeconds - start
        val state = if (duration >= config.briefGlanceGraceSeconds) {
            AttentionState.LOOKING_AWAY
        } else {
            AttentionState.BRIEF_GLANCE
        }
        return DistractionObservation(state, duration, 0.0, pose)
    }

    /** Excludes periods when CameraX itself is inactive from absence timing. */
    fun markCameraUnavailable(timestampSeconds: Double): DistractionObservation {
        requireMonotonicDistractionTimestamp(timestampSeconds, lastTimestamp)
        lastTimestamp = timestampSeconds
        awaySince = null
        faceAbsentSince = null
        return DistractionObservation(AttentionState.POSE_UNAVAILABLE, 0.0, 0.0, null)
    }
}

private fun requireMonotonicDistractionTimestamp(timestampSeconds: Double, previous: Double?) {
    require(timestampSeconds.isFinite()) { "timestampSeconds must be finite." }
    require(previous == null || timestampSeconds >= previous) { "Timestamps must be monotonic." }
}
