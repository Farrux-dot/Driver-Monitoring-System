package com.example.dms.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import java.nio.ByteBuffer

/** One normalized MediaPipe point in upright, unmirrored analysis coordinates. */
internal data class NormalizedLandmarkPoint(
    val x: Float,
    val y: Float,
    val z: Float,
)

internal data class FaceLandmarkDetection(
    val landmarks: List<NormalizedLandmarkPoint>,
    val inferenceLatencyMs: Double,
)

/**
 * Converts CameraX RGBA frames and runs MediaPipe Face Landmarker on the CPU.
 *
 * This processor is created and used by the camera analysis executor. VIDEO
 * mode is synchronous and enables MediaPipe tracking between ordered frames.
 */
internal class FaceLandmarkerProcessor(
    private val context: Context,
) : AutoCloseable {
    private var faceLandmarker: FaceLandmarker? = null
    private var packedPixelBuffer: ByteBuffer? = null

    fun detect(image: ImageProxy): FaceLandmarkDetection {
        val landmarker = faceLandmarker ?: createFaceLandmarker().also {
            faceLandmarker = it
        }
        val bitmap = copyToUprightBitmap(image)
        val mpImage = BitmapImageBuilder(bitmap).build()
        val timestampMs = image.imageInfo.timestamp / NANOS_PER_MILLISECOND
        val startedAtNanos = SystemClock.elapsedRealtimeNanos()

        return try {
            val result = landmarker.detectForVideo(mpImage, timestampMs)
            val landmarks = result.faceLandmarks()
                .firstOrNull()
                .orEmpty()
                .map { point ->
                    NormalizedLandmarkPoint(
                        x = point.x(),
                        y = point.y(),
                        z = point.z(),
                    )
                }
            FaceLandmarkDetection(
                landmarks = landmarks,
                inferenceLatencyMs =
                    (SystemClock.elapsedRealtimeNanos() - startedAtNanos) /
                    NANOS_PER_MILLISECOND_DOUBLE,
            )
        } finally {
            mpImage.close()
        }
    }

    /**
     * Materializes CameraX rotation before inference.
     *
     * MediaPipe returns landmarks in the unrotated input-image coordinate
     * system even when rotation is supplied as processing metadata. Rotating
     * the pixels makes that output genuinely upright. The image remains
     * unmirrored; CameraX applies front-camera mirroring only to the overlay.
     */
    private fun copyToUprightBitmap(image: ImageProxy): Bitmap {
        val source = copyToBitmap(image)
        val rotationDegrees = image.imageInfo.rotationDegrees
        if (rotationDegrees == 0) return source

        val rotation = Matrix().apply {
            postRotate(rotationDegrees.toFloat())
        }
        return try {
            Bitmap.createBitmap(
                source,
                0,
                0,
                source.width,
                source.height,
                rotation,
                true,
            )
        } finally {
            source.recycle()
        }
    }

    private fun createFaceLandmarker(): FaceLandmarker {
        val baseOptions = BaseOptions.builder()
            .setDelegate(Delegate.CPU)
            .setModelAssetPath(MODEL_ASSET_PATH)
            .build()
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.VIDEO)
            .setNumFaces(NUM_FACES)
            .setMinFaceDetectionConfidence(MIN_FACE_DETECTION_CONFIDENCE)
            .setMinFacePresenceConfidence(MIN_FACE_PRESENCE_CONFIDENCE)
            .setMinTrackingConfidence(MIN_TRACKING_CONFIDENCE)
            .setOutputFaceBlendshapes(false)
            .setOutputFacialTransformationMatrixes(false)
            .build()
        return FaceLandmarker.createFromOptions(context, options)
    }

    private fun copyToBitmap(image: ImageProxy): Bitmap {
        // BitmapImageBuilder transfers this bitmap into MPImage. Closing MPImage
        // recycles it, so a bitmap must not be reused across detections.
        val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)

        val plane = image.planes.firstOrNull()
            ?: error("RGBA CameraX frame contains no image plane")
        require(plane.pixelStride == BYTES_PER_RGBA_PIXEL) {
            "Expected RGBA pixel stride $BYTES_PER_RGBA_PIXEL, received ${plane.pixelStride}"
        }

        val packedRowBytes = image.width * BYTES_PER_RGBA_PIXEL
        if (plane.rowStride == packedRowBytes) {
            val pixels = plane.buffer.duplicate().apply { rewind() }
            bitmap.copyPixelsFromBuffer(pixels)
            return bitmap
        }

        val requiredCapacity = packedRowBytes * image.height
        val packed = packedPixelBuffer
            ?.takeIf { it.capacity() >= requiredCapacity }
            ?: ByteBuffer.allocateDirect(requiredCapacity).also { packedPixelBuffer = it }
        packed.clear()
        val source = plane.buffer.duplicate()
        repeat(image.height) { row ->
            val rowStart = row * plane.rowStride
            source.position(rowStart)
            source.limit(rowStart + packedRowBytes)
            packed.put(source.slice())
            source.clear()
        }
        packed.flip()
        bitmap.copyPixelsFromBuffer(packed)
        return bitmap
    }

    override fun close() {
        faceLandmarker?.close()
        faceLandmarker = null
        packedPixelBuffer = null
    }

    private companion object {
        const val MODEL_ASSET_PATH = "face_landmarker.task"
        const val NUM_FACES = 1
        const val MIN_FACE_DETECTION_CONFIDENCE = 0.5f
        const val MIN_FACE_PRESENCE_CONFIDENCE = 0.5f
        const val MIN_TRACKING_CONFIDENCE = 0.5f
        const val BYTES_PER_RGBA_PIXEL = 4
        const val NANOS_PER_MILLISECOND = 1_000_000L
        const val NANOS_PER_MILLISECOND_DOUBLE = 1_000_000.0
    }
}
