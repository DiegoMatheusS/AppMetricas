package br.com.medidor.app.ui

import android.media.Image
import br.com.medidor.app.domain.ObjectPointCloud
import br.com.medidor.app.domain.ObjectScanAnalysis
import com.google.ar.core.Frame
import com.google.ar.core.Pose
import com.google.ar.core.exceptions.NotYetAvailableException
import java.nio.ByteOrder
import kotlin.math.hypot
import kotlin.math.sqrt

/** Turns each new ARCore raw depth image into coloured points around the anchored object. */
internal class ObjectScanDepthReader {
    private companion object {
        const val MINIMUM_CONFIDENCE = 128
        const val NEAREST_METERS = .15f
        const val FARTHEST_METERS = 3f
        const val MINIMUM_STEP_METERS = .015f
        const val FLOOR_SKIP_METERS = .005f
    }

    private var lastDepthTimestamp = 0L
    private var lastCamera: FloatArray? = null
    private val transform = FloatArray(16)

    fun reset() {
        lastDepthTimestamp = 0L
        lastCamera = null
    }

    /** Points are stored relative to [anchor]. Returns true when a new viewpoint was added. */
    fun capture(frame: Frame, anchor: Pose, cloud: ObjectPointCloud): Boolean {
        val cameraToAnchor = anchor.inverse().compose(frame.camera.pose)
        val position = cameraToAnchor.translation
        // Standing still repeats the same depth errors, so only new positions count.
        lastCamera?.let { if (distance(it, position) < MINIMUM_STEP_METERS) return false }
        return try {
            frame.acquireRawDepthImage16Bits().use { depth ->
                if (depth.timestamp == lastDepthTimestamp) return false
                frame.acquireRawDepthConfidenceImage().use { confidence ->
                    frame.acquireCameraImage().use { photo ->
                        cameraToAnchor.toMatrix(transform, 0)
                        cloud.beginCapture()
                        read(frame, depth, confidence, photo, cloud)
                    }
                }
                lastDepthTimestamp = depth.timestamp
                lastCamera = position
            }
            true
        } catch (_: NotYetAvailableException) { false }
    }

    private fun read(frame: Frame, depth: Image, confidence: Image,
                     photo: Image, cloud: ObjectPointCloud) {
        val texture = frame.camera.textureIntrinsics
        val scaleX = depth.width.toFloat() / texture.imageDimensions[0]
        val scaleY = depth.height.toFloat() / texture.imageDimensions[1]
        val focalX = texture.focalLength[0] * scaleX
        val focalY = texture.focalLength[1] * scaleY
        val centerX = texture.principalPoint[0] * scaleX
        val centerY = texture.principalPoint[1] * scaleY
        val image = frame.camera.imageIntrinsics
        val photoFocal = image.focalLength
        val photoCenter = image.principalPoint
        val depthPlane = depth.planes[0]
        val depthBuffer = depthPlane.buffer.order(ByteOrder.LITTLE_ENDIAN)
        val confidencePlane = confidence.planes[0]
        val confidenceBuffer = confidencePlane.buffer
        val colors = ArImageColors(photo)
        val depthRow = depthPlane.rowStride
        val depthStep = depthPlane.pixelStride
        val confidenceRow = confidencePlane.rowStride
        val confidenceStep = confidencePlane.pixelStride
        for (row in 0 until depth.height) for (column in 0 until depth.width) {
            val trust = confidenceBuffer.get(row * confidenceRow + column * confidenceStep).toInt() and 255
            if (trust < MINIMUM_CONFIDENCE) continue
            val millimeters = depthBuffer.getShort(row * depthRow + column * depthStep).toInt() and 0xFFFF
            val distance = millimeters / 1000f
            if (distance < NEAREST_METERS || distance > FARTHEST_METERS) continue
            // ARCore camera space: X right, Y up, looking along -Z.
            val sideways = (column + .5f - centerX) / focalX
            val downward = (row + .5f - centerY) / focalY
            val cx = sideways * distance
            val cy = -downward * distance
            val cz = -distance
            val x = transform[0] * cx + transform[4] * cy + transform[8] * cz + transform[12]
            val y = transform[1] * cx + transform[5] * cy + transform[9] * cz + transform[13]
            val z = transform[2] * cx + transform[6] * cy + transform[10] * cz + transform[14]
            if (y < FLOOR_SKIP_METERS || hypot(x, z) > ObjectScanAnalysis.MAXIMUM_RADIUS) continue
            // The camera image may have another aspect ratio, so it is sampled through its own intrinsics.
            val px = (sideways * photoFocal[0] + photoCenter[0]).toInt()
            val py = (downward * photoFocal[1] + photoCenter[1]).toInt()
            if (px !in 0 until photo.width || py !in 0 until photo.height) continue
            cloud.add(x, y, z, colors.at(px, py))
        }
    }

    private fun distance(a: FloatArray, b: FloatArray): Float {
        val x = a[0] - b[0]
        val y = a[1] - b[1]
        val z = a[2] - b[2]
        return sqrt(x * x + y * y + z * z)
    }
}
