package br.com.medidor.app.domain

/** An image whose colours can be read between its pixels. */
internal interface EdgePicture {
    val width: Int
    val height: Int
    /**
     * Red, green and blue from 0 to 1 at a position in pixels, repeating the border outside the
     * image. [step] is the distance to the next reading: smaller details would only be noise.
     */
    fun read(x: Double, y: Double, step: Double, into: FloatArray)
    /** Brightness, from 0 to 255, of one pixel. */
    fun luma(x: Int, y: Int): Int
}

/**
 * Copy of a camera image in the YUV 4:2:0 format, so it can be read after the camera reuses its own.
 * These images are small, about the size of the input of the model, and are read as they are.
 */
internal class YuvPicture(
    override val width: Int, override val height: Int,
    private val y: Plane, private val u: Plane, private val v: Plane
) : EdgePicture {
    class Plane(val bytes: ByteArray, val rowStride: Int, val pixelStride: Int) {
        fun at(x: Int, y: Int) = bytes[y * rowStride + x * pixelStride].toInt() and 255
    }

    override fun luma(x: Int, y: Int) = this.y.at(x, y)

    override fun read(x: Double, y: Double, step: Double, into: FloatArray) {
        val column = (x - .5).coerceIn(0.0, width - 1.0)
        val row = (y - .5).coerceIn(0.0, height - 1.0)
        val left = column.toInt()
        val top = row.toInt()
        val right = (left + 1).coerceAtMost(width - 1)
        val bottom = (top + 1).coerceAtMost(height - 1)
        val shareX = column - left
        val shareY = row - top
        val luma = (this.y.at(left, top) * (1 - shareX) + this.y.at(right, top) * shareX) * (1 - shareY) +
            (this.y.at(left, bottom) * (1 - shareX) + this.y.at(right, bottom) * shareX) * shareY
        // The eye and the model tolerate coarse colours; the edges come from the brightness.
        val colorX = (column + .5).toInt().coerceAtMost(width - 1) / 2
        val colorY = (row + .5).toInt().coerceAtMost(height - 1) / 2
        val cb = u.at(colorX, colorY) - 128
        val cr = v.at(colorX, colorY) - 128
        into[0] = ((luma + 1.402 * cr) / 255).coerceIn(0.0, 1.0).toFloat()
        into[1] = ((luma - .344136 * cb - .714136 * cr) / 255).coerceIn(0.0, 1.0).toFloat()
        into[2] = ((luma + 1.772 * cb) / 255).coerceIn(0.0, 1.0).toFloat()
    }
}

/** A photograph as ARGB [pixels], row by row. */
internal class PixelPicture(override val width: Int, override val height: Int, private val pixels: IntArray) : EdgePicture {
    init { require(width > 0 && height > 0 && pixels.size == width * height) }

    /** The same photograph with half of the size, each pixel the average of four. */
    private val half: PixelPicture? by lazy {
        if (width < 4 || height < 4) null else PixelPicture(width / 2, height / 2, IntArray((width / 2) * (height / 2)) { index ->
            val at = index / (width / 2) * 2 * width + index % (width / 2) * 2
            var color = 0
            for (shift in 0..16 step 8) {
                fun part(pixel: Int) = (pixels[pixel] ushr shift) and 255
                color = color or ((part(at) + part(at + 1) + part(at + width) + part(at + width + 1) + 2) / 4 shl shift)
            }
            color
        })
    }

    override fun luma(x: Int, y: Int): Int {
        val color = pixels[y * width + x]
        return (299 * ((color ushr 16) and 255) + 587 * ((color ushr 8) and 255) + 114 * (color and 255)) / 1000
    }

    override fun read(x: Double, y: Double, step: Double, into: FloatArray) {
        val smaller = if (step >= 2) half else null
        if (smaller != null) {
            smaller.read(x / 2, y / 2, step / 2, into)
            return
        }
        val column = (x - .5).coerceIn(0.0, width - 1.0)
        val row = (y - .5).coerceIn(0.0, height - 1.0)
        val left = column.toInt()
        val top = row.toInt()
        val right = (left + 1).coerceAtMost(width - 1)
        val bottom = (top + 1).coerceAtMost(height - 1)
        val shareX = column - left
        val shareY = row - top
        for (channel in 0..2) {
            fun part(x: Int, y: Int) = (pixels[y * width + x] ushr (16 - channel * 8)) and 255
            into[channel] = (((part(left, top) * (1 - shareX) + part(right, top) * shareX) * (1 - shareY) +
                (part(left, bottom) * (1 - shareX) + part(right, bottom) * shareX) * shareY) / 255).toFloat()
        }
    }
}

/** Input of the segmentation model: colours of a region and a fourth channel that marks the touch. */
internal object EdgeModelInput {
    const val CHANNELS = 4
    /** Radius, in cells, of the mark. */
    private const val TOUCH = 5

    fun fill(picture: EdgePicture, region: MaskRegion, touch: Pair<Double, Double>, size: Int, into: FloatArray) {
        require(into.size == size * size * CHANNELS)
        val color = FloatArray(3)
        val step = minOf(region.width, region.height) / size
        val touchX = (touch.first - region.left) * size / region.width - .5
        val touchY = (touch.second - region.top) * size / region.height - .5
        var index = 0
        for (row in 0 until size) {
            val y = region.top + (row + .5) * region.height / size
            for (column in 0 until size) {
                picture.read(region.left + (column + .5) * region.width / size, y, step, color)
                into[index++] = color[0]
                into[index++] = color[1]
                into[index++] = color[2]
                val x = column - touchX
                val down = row - touchY
                into[index++] = if (x * x + down * down <= TOUCH * TOUCH) 1f else 0f
            }
        }
    }
}
