package com.example.dms.camera

/**
 * Estimates frame rate from timestamps observed inside a rolling time window.
 *
 * The caller supplies monotonic nanosecond timestamps. Keeping this class free
 * of Android dependencies makes the timing calculation straightforward to test.
 */
internal class FrameRateEstimator(
    private val windowNanos: Long = DEFAULT_WINDOW_NANOS,
) {
    private val timestamps = ArrayDeque<Long>()

    init {
        require(windowNanos > 0) { "windowNanos must be positive" }
    }

    fun record(timestampNanos: Long): Double {
        require(timestampNanos >= 0) { "timestampNanos must not be negative" }

        if (timestamps.isNotEmpty() && timestampNanos < timestamps.last()) {
            // A new stream may use a different monotonic time base.
            timestamps.clear()
        }

        timestamps.addLast(timestampNanos)
        val cutoff = timestampNanos - windowNanos
        while (timestamps.size > 1 && timestamps.first() < cutoff) {
            timestamps.removeFirst()
        }

        if (timestamps.size < 2) return 0.0

        val elapsedNanos = timestamps.last() - timestamps.first()
        if (elapsedNanos <= 0) return 0.0

        return (timestamps.size - 1) * NANOS_PER_SECOND.toDouble() / elapsedNanos
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val DEFAULT_WINDOW_NANOS = NANOS_PER_SECOND
    }
}

internal data class FrameDimensions(
    val width: Int,
    val height: Int,
)

/** Converts sensor-buffer dimensions to the orientation presented to the user. */
internal fun orientedFrameDimensions(
    width: Int,
    height: Int,
    rotationDegrees: Int,
): FrameDimensions {
    require(width > 0 && height > 0) { "Frame dimensions must be positive" }
    require(rotationDegrees in setOf(0, 90, 180, 270)) {
        "rotationDegrees must be 0, 90, 180, or 270"
    }

    return if (rotationDegrees == 90 || rotationDegrees == 270) {
        FrameDimensions(width = height, height = width)
    } else {
        FrameDimensions(width = width, height = height)
    }
}
