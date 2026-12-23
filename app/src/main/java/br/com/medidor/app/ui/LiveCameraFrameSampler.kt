package br.com.medidor.app.ui

import androidx.camera.core.ImageProxy
import br.com.medidor.app.domain.ImageCropGeometry
import kotlin.math.max

/**
 * Samples only the CameraX cropRect (shared with PreviewView through ViewPort),
 * rotating the cropped YUV frame upright before color conversion.
 */
internal data class LiveRgbFrame(val width: Int, val height: Int, val pixels: IntArray)

internal object LiveCameraFrameSampler {
    /** Enough for the outline of one large object. */
    const val COARSE = 192
    /** Keeps thin things, such as the wire of a paper clip. */
    const val DETAILED = 512

    /** The picture has at most [longest] pixels on its longer side. */
    fun sample(image: ImageProxy, longest: Int = COARSE): LiveRgbFrame? {
        val planes = image.planes
        if (planes.size < 3) return null
        val crop = image.cropRect
        if (crop.left < 0 || crop.top < 0 || crop.right > image.width ||
            crop.bottom > image.height || crop.width() < 8 || crop.height() < 8) return null
        val geometry = try {
            ImageCropGeometry(crop.left, crop.top, crop.width(), crop.height(),
                image.imageInfo.rotationDegrees)
        } catch (_: IllegalArgumentException) { return null }
        val scale = longest.toDouble() / max(geometry.uprightWidth,geometry.uprightHeight)
        val width = (geometry.uprightWidth * scale).toInt().coerceIn(8,longest)
        val height = (geometry.uprightHeight * scale).toInt().coerceIn(8,longest)
        val output = IntArray(width * height)
        val luma = planes[0]
        val u = planes[1]
        val v = planes[2]
        val yBuffer = luma.buffer
        val uBuffer = u.buffer
        val vBuffer = v.buffer
        try {
            for (row in 0 until height) for (col in 0 until width) {
                val uprightX = ((col + .5) * geometry.uprightWidth / width)
                    .toInt().coerceIn(0,geometry.uprightWidth-1)
                val uprightY = ((row + .5) * geometry.uprightHeight / height)
                    .toInt().coerceIn(0,geometry.uprightHeight-1)
                val (sourceX,sourceY) = geometry.rawCoordinates(uprightX,uprightY)
                val yValue = if (longest <= COARSE) yBuffer.get(sourceY*luma.rowStride +
                    sourceX*luma.pixelStride).toInt() and 255
                else brightness(geometry, luma, col, row, width, height)
                val chromaU = (uBuffer.get((sourceY/2)*u.rowStride +
                    (sourceX/2)*u.pixelStride).toInt() and 255)-128
                val chromaV = (vBuffer.get((sourceY/2)*v.rowStride +
                    (sourceX/2)*v.pixelStride).toInt() and 255)-128
                val c = (yValue-16).coerceAtLeast(0)
                val red = ((298*c+409*chromaV+128) shr 8).coerceIn(0,255)
                val green = ((298*c-100*chromaU-208*chromaV+128) shr 8)
                    .coerceIn(0,255)
                val blue = ((298*c+516*chromaU+128) shr 8).coerceIn(0,255)
                output[row*width+col] =
                    -0x1000000 or (red shl 16) or (green shl 8) or blue
            }
        } catch (_: IndexOutOfBoundsException) {
            // Some YUV devices expose unusual plane capacities. Drop the frame
            // rather than reading invalid pixels or crashing the camera.
            return null
        }
        return LiveRgbFrame(width,height,output)
    }

    /** Average of four readings spread over the output pixel, so nothing thin falls between two of them. */
    private fun brightness(geometry: ImageCropGeometry, luma: ImageProxy.PlaneProxy, col: Int, row: Int, width: Int, height: Int): Int {
        var sum = 0
        for (part in 0..3) {
            val x = ((col + .25 + .5 * (part and 1)) * geometry.uprightWidth / width).toInt().coerceIn(0, geometry.uprightWidth - 1)
            val y = ((row + .25 + .5 * (part shr 1)) * geometry.uprightHeight / height).toInt().coerceIn(0, geometry.uprightHeight - 1)
            val (sourceX, sourceY) = geometry.rawCoordinates(x, y)
            sum += luma.buffer.get(sourceY * luma.rowStride + sourceX * luma.pixelStride).toInt() and 255
        }
        return (sum + 2) / 4
    }
}
