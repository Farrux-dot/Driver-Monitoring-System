package com.example.dms.vision

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewCoordinateMapperTest {
    @Test
    fun convertsNormalizedLandmarksToUprightPixelsWithoutManualMirroring() {
        val landmarks = listOf(
            NormalizedLandmarkPoint(x = 0.25f, y = 0.5f, z = -0.1f),
            NormalizedLandmarkPoint(x = 0.75f, y = 0.2f, z = 0.1f),
        )
        val coordinates = normalizedLandmarksToPixelCoordinates(
            landmarks = landmarks,
            imageWidth = 720,
            imageHeight = 960,
        )

        assertEquals(180f, coordinates[0], 0.001f)
        assertEquals(480f, coordinates[1], 0.001f)
        assertEquals(540f, coordinates[2], 0.001f)
        assertEquals(192f, coordinates[3], 0.001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidImageDimensions() {
        normalizedLandmarksToPixelCoordinates(
            landmarks = emptyList(),
            imageWidth = 0,
            imageHeight = 960,
        )
    }

    @Test
    fun rebuildsPreviewPointsAfterCameraXTransformsCoordinateArray() {
        val points = pixelCoordinatesToPreviewPoints(
            floatArrayOf(10f, 20f, 30f, 40f),
        )

        assertEquals(2, points.size)
        assertEquals(10f, points[0].x, 0.001f)
        assertEquals(20f, points[0].y, 0.001f)
        assertEquals(30f, points[1].x, 0.001f)
        assertEquals(40f, points[1].y, 0.001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAnUnpairedCoordinateArray() {
        pixelCoordinatesToPreviewPoints(floatArrayOf(10f, 20f, 30f))
    }
}
