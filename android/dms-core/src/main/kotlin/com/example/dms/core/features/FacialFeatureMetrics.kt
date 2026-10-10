package com.example.dms.core.features

import kotlin.math.hypot

/** One MediaPipe landmark in the upright, unmirrored analysis image. */
data class NormalizedLandmark(
    val x: Double,
    val y: Double,
    val z: Double,
)

data class EyeAspectRatioMetrics(
    val leftEar: Double,
    val rightEar: Double,
) {
    val averageEar: Double
        get() = (leftEar + rightEar) / 2.0
}

data class MouthOpeningRatioMetrics(
    val openingRatio: Double,
)

data class FacialFeatureMetrics(
    val eyes: EyeAspectRatioMetrics,
    val mouth: MouthOpeningRatioMetrics,
)

/** Landmark indices frozen by shared/contracts/landmarks-v1.json. */
object FacialFeatureLandmarks {
    val LEFT_EYE: List<Int> = listOf(33, 160, 158, 133, 153, 144)
    val RIGHT_EYE: List<Int> = listOf(362, 385, 387, 263, 373, 380)
    const val UPPER_LIP_CENTER: Int = 13
    const val LOWER_LIP_CENTER: Int = 14
    const val LEFT_MOUTH_CORNER: Int = 61
    const val RIGHT_MOUTH_CORNER: Int = 291
}

fun measureFacialFeatures(landmarks: List<NormalizedLandmark>): FacialFeatureMetrics =
    FacialFeatureMetrics(
        eyes = measureEyes(landmarks),
        mouth = measureMouth(landmarks),
    )

fun measureEyes(landmarks: List<NormalizedLandmark>): EyeAspectRatioMetrics =
    EyeAspectRatioMetrics(
        leftEar = calculateEyeAspectRatio(landmarks, FacialFeatureLandmarks.LEFT_EYE),
        rightEar = calculateEyeAspectRatio(landmarks, FacialFeatureLandmarks.RIGHT_EYE),
    )

fun calculateEyeAspectRatio(
    landmarks: List<NormalizedLandmark>,
    eyeIndices: List<Int>,
): Double {
    require(eyeIndices.size == EYE_POINT_COUNT) {
        "EAR requires exactly six ordered eye-contour indices."
    }
    val points = eyeIndices.map { index -> requiredLandmark(landmarks, index, "eye") }
    val horizontalDistance = distance(points[0], points[3])
    require(horizontalDistance != 0.0) { "Eye corners overlap; EAR is undefined." }

    return (distance(points[1], points[5]) + distance(points[2], points[4])) /
        (2.0 * horizontalDistance)
}

fun measureMouth(landmarks: List<NormalizedLandmark>): MouthOpeningRatioMetrics =
    MouthOpeningRatioMetrics(openingRatio = calculateMouthOpeningRatio(landmarks))

fun calculateMouthOpeningRatio(landmarks: List<NormalizedLandmark>): Double {
    val upperLip = requiredLandmark(
        landmarks,
        FacialFeatureLandmarks.UPPER_LIP_CENTER,
        "mouth",
    )
    val lowerLip = requiredLandmark(
        landmarks,
        FacialFeatureLandmarks.LOWER_LIP_CENTER,
        "mouth",
    )
    val leftCorner = requiredLandmark(
        landmarks,
        FacialFeatureLandmarks.LEFT_MOUTH_CORNER,
        "mouth",
    )
    val rightCorner = requiredLandmark(
        landmarks,
        FacialFeatureLandmarks.RIGHT_MOUTH_CORNER,
        "mouth",
    )
    val mouthWidth = distance(leftCorner, rightCorner)
    require(mouthWidth != 0.0) {
        "Mouth corners overlap; mouth-opening ratio is undefined."
    }
    return distance(upperLip, lowerLip) / mouthWidth
}

private fun requiredLandmark(
    landmarks: List<NormalizedLandmark>,
    index: Int,
    feature: String,
): NormalizedLandmark = landmarks.getOrNull(index)
    ?: throw IllegalArgumentException(
        "Face landmarks do not include the required $feature contour index $index.",
    )

private fun distance(first: NormalizedLandmark, second: NormalizedLandmark): Double =
    hypot(first.x - second.x, first.y - second.y)

private const val EYE_POINT_COUNT = 6
