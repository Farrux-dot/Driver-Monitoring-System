package com.example.dms.vision

import com.example.dms.core.features.HeadPose
import com.example.dms.core.features.HeadPoseGeometry
import com.example.dms.core.features.NormalizedLandmark
import com.example.dms.core.features.rotationMatrixToEulerAngles
import org.opencv.android.OpenCVLoader
import org.opencv.calib3d.Calib3d
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint2f
import org.opencv.core.MatOfPoint3f
import org.opencv.core.Point
import org.opencv.core.Point3

internal class HeadPoseEstimationException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** Desktop-parity six-point solvePnP estimator for upright, unmirrored frames. */
internal class OpenCvHeadPoseEstimator {
    init {
        try {
            if (!OpenCVLoader.initLocal()) {
                throw HeadPoseEstimationException("OpenCV native initialization failed.")
            }
        } catch (error: UnsatisfiedLinkError) {
            throw HeadPoseEstimationException("OpenCV native library could not be loaded.", error)
        }
    }

    fun estimate(
        landmarks: List<NormalizedLandmark>,
        imageWidth: Int,
        imageHeight: Int,
    ): HeadPose {
        require(imageWidth > 0 && imageHeight > 0) { "Image dimensions must be positive." }
        val imagePoints = HeadPoseGeometry.LANDMARK_INDICES.map { index ->
            val point = landmarks.getOrNull(index)
                ?: throw HeadPoseEstimationException(
                    "Face landmarks do not include required head-pose index $index.",
                )
            Point(
                point.x * (imageWidth - 1).toDouble(),
                point.y * (imageHeight - 1).toDouble(),
            )
        }
        val objectPoints = HeadPoseGeometry.FACE_MODEL_POINTS.map {
            Point3(it.x, it.y, it.z)
        }

        val objectPointMatrix = MatOfPoint3f(*objectPoints.toTypedArray())
        val imagePointMatrix = MatOfPoint2f(*imagePoints.toTypedArray())
        val cameraMatrix = Mat.eye(MATRIX_DIMENSION, MATRIX_DIMENSION, CvType.CV_64F)
        val distortion = MatOfDouble(0.0, 0.0, 0.0, 0.0)
        val rotationVector = Mat()
        val translationVector = Mat()
        val rotationMatrix = Mat()

        return try {
            val focalLength = imageWidth.toDouble()
            cameraMatrix.put(
                0,
                0,
                focalLength, 0.0, imageWidth / 2.0,
                0.0, focalLength, imageHeight / 2.0,
                0.0, 0.0, 1.0,
            )
            val success = Calib3d.solvePnP(
                objectPointMatrix,
                imagePointMatrix,
                cameraMatrix,
                distortion,
                rotationVector,
                translationVector,
                false,
                Calib3d.SOLVEPNP_ITERATIVE,
            )
            if (!success) {
                throw HeadPoseEstimationException("OpenCV could not estimate head pose.")
            }
            Calib3d.Rodrigues(rotationVector, rotationMatrix)
            val values = DoubleArray(MATRIX_VALUE_COUNT)
            rotationMatrix.get(0, 0, values)
            rotationMatrixToEulerAngles(
                values.toList().chunked(MATRIX_DIMENSION),
            )
        } finally {
            objectPointMatrix.release()
            imagePointMatrix.release()
            cameraMatrix.release()
            distortion.release()
            rotationVector.release()
            translationVector.release()
            rotationMatrix.release()
        }
    }

    private companion object {
        const val MATRIX_DIMENSION = 3
        const val MATRIX_VALUE_COUNT = 9
    }
}
