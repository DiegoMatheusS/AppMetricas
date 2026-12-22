package br.com.medidor.app.ui

import android.media.Image

internal object ArCameraImageSampler {
    /** Sensor orientation is retained for ARCore IMAGE_PIXELS coordinate conversion. */
    fun sample(image: Image): LiveRgbFrame {
        val width = (192.0 * image.width / maxOf(image.width, image.height)).toInt().coerceAtLeast(8)
        val height = (192.0 * image.height / maxOf(image.width, image.height)).toInt().coerceAtLeast(8)
        val colors = ArImageColors(image)
        val output = IntArray(width * height)
        for (row in 0 until height) for (column in 0 until width) {
            val sx = ((column + .5) * image.width / width).toInt().coerceAtMost(image.width - 1)
            val sy = ((row + .5) * image.height / height).toInt().coerceAtMost(image.height - 1)
            output[row * width + column] = colors.at(sx, sy)
        }
        return LiveRgbFrame(width, height, output)
    }
}

/** Reads ARGB colours from a YUV_420_888 image, in sensor orientation. Valid while the image is open. */
internal class ArImageColors(image: Image) {
    private val y = image.planes[0]
    private val u = image.planes[1]
    private val v = image.planes[2]
    private val yBuffer = y.buffer
    private val uBuffer = u.buffer
    private val vBuffer = v.buffer
    private val yRow = y.rowStride
    private val yStep = y.pixelStride
    private val uRow = u.rowStride
    private val uStep = u.pixelStride
    private val vRow = v.rowStride
    private val vStep = v.pixelStride

    fun at(column: Int, row: Int): Int {
        val luma = yBuffer.get(row * yRow + column * yStep).toInt() and 255
        val cb = (uBuffer.get(row / 2 * uRow + column / 2 * uStep).toInt() and 255) - 128
        val cr = (vBuffer.get(row / 2 * vRow + column / 2 * vStep).toInt() and 255) - 128
        val red = (luma + 1.402 * cr).toInt().coerceIn(0, 255)
        val green = (luma - .344136 * cb - .714136 * cr).toInt().coerceIn(0, 255)
        val blue = (luma + 1.772 * cb).toInt().coerceIn(0, 255)
        return (255 shl 24) or (red shl 16) or (green shl 8) or blue
    }
}
