package br.com.medidor.app.domain

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where a picture goes in the model that finds pieces, whose input is always upright: a wide picture
 * is turned, and it is made as large as fits.
 */
internal class PieceModelView(private val width: Int, private val height: Int) {
    companion object {
        const val WIDTH = 768
        const val HEIGHT = 1024
        const val CHANNELS = 3
        /** Pixels of the input on each side of a cell of the answer. */
        const val CELL = 4
        /** Color of the part of the input without picture: the average of the photographs the model learned from. */
        private val EMPTY = floatArrayOf(.485f, .456f, .406f)

        /** The longest side worth reading for a picture with this shape. */
        fun longest(width: Int, height: Int): Int =
            (maxOf(width, height) * scale(width, height)).roundToInt().coerceAtLeast(CELL * 8)

        private fun scale(width: Int, height: Int) =
            min(WIDTH / min(width, height).toDouble(), HEIGHT / maxOf(width, height).toDouble())
    }

    init { require(width > 0 && height > 0) }

    private val turned = width > height
    private val scale = scale(width, height)
    /** Part of the input that the picture takes. */
    val usedWidth = (min(width, height) * scale).roundToInt().coerceAtMost(WIDTH)
    val usedHeight = (maxOf(width, height) * scale).roundToInt().coerceAtMost(HEIGHT)
    /** Pixels of the picture on each side of a cell of the answer. */
    val cell = CELL / scale

    fun toModel(point: PlanPixel) = (if (turned) PlanPixel(point.y, width - point.x) else point) * scale

    fun toPicture(point: PlanPixel) = (point * (1 / scale)).let { if (turned) PlanPixel(width - it.y, it.x) else it }

    /** Writes the [picture] as red, green and blue from 0 to 1. */
    fun fill(picture: EdgePicture, into: FloatArray) {
        require(picture.width == width && picture.height == height && into.size == WIDTH * HEIGHT * CHANNELS)
        val color = FloatArray(CHANNELS)
        var at = 0
        for (row in 0 until HEIGHT) for (column in 0 until WIDTH) {
            if (column < usedWidth && row < usedHeight) {
                val x = (column + .5) / scale
                val y = (row + .5) / scale
                if (turned) picture.read(width - y, x, 1 / scale, color) else picture.read(x, y, 1 / scale, color)
                color.copyInto(into, at)
            } else EMPTY.copyInto(into, at)
            at += CHANNELS
        }
    }
}
