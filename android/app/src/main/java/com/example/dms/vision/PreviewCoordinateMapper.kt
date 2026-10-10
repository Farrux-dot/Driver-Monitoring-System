package com.example.dms.vision

import com.example.dms.core.features.NormalizedLandmark

internal data class PreviewPoint(
    val x: Float,
    val y: Float,
)

/**
 * Converts normalized MediaPipe output to pixels in its upright analysis image.
 * CameraX performs the later crop, rotation, and front-camera mirror transform.
 */
internal fun normalizedLandmarksToPixelCoordinates(
    landmarks: List<NormalizedLandmark>,
    imageWidth: Int,
    imageHeight: Int,
): FloatArray {
    require(imageWidth > 0 && imageHeight > 0) { "Image dimensions must be positive" }

    return FloatArray(landmarks.size * COORDINATES_PER_POINT).also { coordinates ->
        landmarks.forEachIndexed { index, landmark ->
            val coordinateIndex = index * COORDINATES_PER_POINT
            coordinates[coordinateIndex] = (landmark.x * imageWidth).toFloat()
            coordinates[coordinateIndex + 1] = (landmark.y * imageHeight).toFloat()
        }
    }
}

internal fun pixelCoordinatesToPreviewPoints(coordinates: FloatArray): List<PreviewPoint> {
    require(coordinates.size % COORDINATES_PER_POINT == 0) {
        "Landmark coordinates must contain x/y pairs"
    }

    return coordinates.asList()
        .chunked(COORDINATES_PER_POINT)
        .map { pair -> PreviewPoint(x = pair[0], y = pair[1]) }
}

private const val COORDINATES_PER_POINT = 2
