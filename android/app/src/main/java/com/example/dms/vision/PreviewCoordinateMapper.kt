package com.example.dms.vision

internal data class PreviewPoint(
    val x: Float,
    val y: Float,
)

/**
 * Converts normalized MediaPipe output to pixels in its upright analysis image.
 * CameraX performs the later crop, rotation, and front-camera mirror transform.
 */
internal fun normalizedLandmarksToPixelCoordinates(
    landmarks: List<NormalizedLandmarkPoint>,
    imageWidth: Int,
    imageHeight: Int,
): FloatArray {
    require(imageWidth > 0 && imageHeight > 0) { "Image dimensions must be positive" }

    return FloatArray(landmarks.size * COORDINATES_PER_POINT).also { coordinates ->
        landmarks.forEachIndexed { index, landmark ->
            val coordinateIndex = index * COORDINATES_PER_POINT
            coordinates[coordinateIndex] = landmark.x * imageWidth
            coordinates[coordinateIndex + 1] = landmark.y * imageHeight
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
