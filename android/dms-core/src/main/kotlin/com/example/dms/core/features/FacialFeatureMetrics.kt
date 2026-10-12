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

    /**
     * Conservative evidence for bilateral closure.
     *
     * Both eyes must be below the configured threshold before this value is
     * classified as closed. An asymmetric squint, glasses reflection, or one
     * noisy contour therefore cannot make the pair look closed by averaging.
     */
    val bilateralClosureEar: Double
        get() = maxOf(leftEar, rightEar)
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
    val LEFT_EYE: List<Int> = listOf(362, 385, 387, 263, 373, 380)
    val RIGHT_EYE: List<Int> = listOf(33, 160, 158, 133, 153, 144)
    const val UPPER_LIP_CENTER: Int = 13
    const val LOWER_LIP_CENTER: Int = 14
    const val LEFT_MOUTH_CORNER: Int = 61
    const val RIGHT_MOUTH_CORNER: Int = 291
}

fun measureFacialFeatures(
    landmarks: List<NormalizedLandmark>,
    imageWidth: Int,
    imageHeight: Int,
): FacialFeatureMetrics =
    FacialFeatureMetrics(
        eyes = measureEyes(landmarks, imageWidth, imageHeight),
        mouth = measureMouth(landmarks, imageWidth, imageHeight),
    )

fun measureEyes(
    landmarks: List<NormalizedLandmark>,
    imageWidth: Int,
    imageHeight: Int,
): EyeAspectRatioMetrics =
    EyeAspectRatioMetrics(
        leftEar = calculateEyeAspectRatio(
            landmarks,
            FacialFeatureLandmarks.LEFT_EYE,
            imageWidth,
            imageHeight,
        ),
        rightEar = calculateEyeAspectRatio(
            landmarks,
            FacialFeatureLandmarks.RIGHT_EYE,
            imageWidth,
            imageHeight,
        ),
    )

fun calculateEyeAspectRatio(
    landmarks: List<NormalizedLandmark>,
    eyeIndices: List<Int>,
    imageWidth: Int,
    imageHeight: Int,
): Double {
    require(eyeIndices.size == EYE_POINT_COUNT) {
        "EAR requires exactly six ordered eye-contour indices."
    }
    val points = eyeIndices.map { index -> requiredLandmark(landmarks, index, "eye") }
    requireValidImageDimensions(imageWidth, imageHeight)
    val horizontalDistance = pixelDistance(points[0], points[3], imageWidth, imageHeight)
    require(horizontalDistance != 0.0) { "Eye corners overlap; EAR is undefined." }

    return (
        pixelDistance(points[1], points[5], imageWidth, imageHeight) +
            pixelDistance(points[2], points[4], imageWidth, imageHeight)
        ) /
        (2.0 * horizontalDistance)
}

fun measureMouth(
    landmarks: List<NormalizedLandmark>,
    imageWidth: Int,
    imageHeight: Int,
): MouthOpeningRatioMetrics = MouthOpeningRatioMetrics(
    openingRatio = calculateMouthOpeningRatio(landmarks, imageWidth, imageHeight),
)

fun calculateMouthOpeningRatio(
    landmarks: List<NormalizedLandmark>,
    imageWidth: Int,
    imageHeight: Int,
): Double {
    requireValidImageDimensions(imageWidth, imageHeight)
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
    val mouthWidth = pixelDistance(leftCorner, rightCorner, imageWidth, imageHeight)
    require(mouthWidth != 0.0) {
        "Mouth corners overlap; mouth-opening ratio is undefined."
    }
    return pixelDistance(upperLip, lowerLip, imageWidth, imageHeight) / mouthWidth
}

private fun requiredLandmark(
    landmarks: List<NormalizedLandmark>,
    index: Int,
    feature: String,
): NormalizedLandmark = landmarks.getOrNull(index)
    ?: throw IllegalArgumentException(
        "Face landmarks do not include the required $feature contour index $index.",
    )

private fun pixelDistance(
    first: NormalizedLandmark,
    second: NormalizedLandmark,
    imageWidth: Int,
    imageHeight: Int,
): Double = hypot(
    (first.x - second.x) * imageWidth,
    (first.y - second.y) * imageHeight,
)

private fun requireValidImageDimensions(imageWidth: Int, imageHeight: Int) {
    require(imageWidth > 0 && imageHeight > 0) { "Image dimensions must be positive." }
}

private const val EYE_POINT_COUNT = 6
