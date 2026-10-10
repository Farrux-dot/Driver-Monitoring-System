package com.example.dms.core.features

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Canonical head rotation in unmirrored camera coordinates, in degrees. */
data class HeadPose(
    val yawDegrees: Double,
    val pitchDegrees: Double,
    val rollDegrees: Double,
)

data class FaceModelPoint3d(
    val x: Double,
    val y: Double,
    val z: Double,
)

/** Geometry frozen by shared/contracts/landmarks-v1.json. */
object HeadPoseGeometry {
    val LANDMARK_INDICES: List<Int> = listOf(1, 152, 33, 263, 61, 291)
    val FACE_MODEL_POINTS: List<FaceModelPoint3d> = listOf(
        FaceModelPoint3d(0.0, 0.0, 0.0),
        FaceModelPoint3d(0.0, 63.6, 12.5),
        FaceModelPoint3d(-43.3, -32.7, 26.0),
        FaceModelPoint3d(43.3, -32.7, 26.0),
        FaceModelPoint3d(-28.9, 28.9, 24.1),
        FaceModelPoint3d(28.9, 28.9, 24.1),
    )
}

/** Converts a row-major 3×3 rotation matrix with the Desktop Euler convention. */
fun rotationMatrixToEulerAngles(rotationMatrix: List<List<Double>>): HeadPose {
    require(rotationMatrix.size == MATRIX_DIMENSION) {
        "rotationMatrix must have three rows."
    }
    require(rotationMatrix.all { it.size == MATRIX_DIMENSION }) {
        "rotationMatrix rows must each contain three values."
    }
    require(rotationMatrix.flatten().all(Double::isFinite)) {
        "rotationMatrix values must be finite."
    }

    val horizontalScale = hypot(rotationMatrix[0][0], rotationMatrix[1][0])
    val pitch = Math.toDegrees(atan2(rotationMatrix[2][1], rotationMatrix[2][2]))
    val yaw = Math.toDegrees(atan2(-rotationMatrix[2][0], horizontalScale))
    val roll = Math.toDegrees(atan2(rotationMatrix[1][0], rotationMatrix[0][0]))
    return canonicalizeHeadPose(HeadPose(yaw, pitch, roll))
}

/** Wraps equivalent full-turn representations into [-180, 180). */
fun canonicalizeHeadPose(pose: HeadPose): HeadPose {
    require(
        pose.yawDegrees.isFinite() &&
            pose.pitchDegrees.isFinite() &&
            pose.rollDegrees.isFinite(),
    ) { "Head-pose angles must be finite." }
    return HeadPose(
        yawDegrees = wrapAngleDegrees(pose.yawDegrees),
        pitchDegrees = wrapAngleDegrees(pose.pitchDegrees),
        rollDegrees = wrapAngleDegrees(pose.rollDegrees),
    )
}

fun isApproximatelyForward(
    pose: HeadPose,
    maximumYawDegrees: Double = 25.0,
    maximumPitchDegrees: Double = 20.0,
    maximumRollDegrees: Double = 25.0,
): Boolean {
    require(minOf(maximumYawDegrees, maximumPitchDegrees, maximumRollDegrees) > 0.0) {
        "Forward-orientation limits must be positive."
    }
    return abs(pose.yawDegrees) <= maximumYawDegrees &&
        abs(pose.pitchDegrees) <= maximumPitchDegrees &&
        abs(pose.rollDegrees) <= maximumRollDegrees
}

private fun wrapAngleDegrees(angle: Double): Double =
    ((angle + HALF_TURN_DEGREES) % FULL_TURN_DEGREES + FULL_TURN_DEGREES) %
        FULL_TURN_DEGREES - HALF_TURN_DEGREES

private const val MATRIX_DIMENSION = 3
private const val HALF_TURN_DEGREES = 180.0
private const val FULL_TURN_DEGREES = 360.0
