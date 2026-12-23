package br.com.medidor.app.domain

/** One value from 0 to 255 per pixel of a plan. */
internal class PlanRaster(val width: Int, val height: Int, val values: ByteArray) {
    init { require(width > 0 && height > 0 && values.size == width * height) }

    /** Outside the image there is only blank paper. */
    operator fun get(x: Int, y: Int): Int =
        if (x in 0 until width && y in 0 until height) values[y * width + x].toInt() and 255 else 0

    /** Rows become columns, so that whatever reads horizontal walls also reads vertical ones. */
    fun turned(): PlanRaster {
        val result = ByteArray(values.size)
        for (y in 0 until height) for (x in 0 until width) result[x * height + y] = values[y * width + x]
        return PlanRaster(height, width, result)
    }

    /** Only what is dark enough to have been drawn. */
    fun drawn() = PlanRaster(width, height, ByteArray(values.size) { if ((values[it].toInt() and 255) > INK) -1 else 0 })

    /** Only what is more likely than not, when each value is a chance. */
    fun on() = PlanRaster(width, height, ByteArray(values.size) { if ((values[it].toInt() and 255) > 127) -1 else 0 })

    /** Blank paper up to [reach] pixels around [segment]. */
    fun without(segment: PixelSegment, reach: Double): PlanRaster {
        val result = values.copyOf()
        fun range(a: Double, b: Double, size: Int) =
            (minOf(a, b) - reach).toInt().coerceIn(0, size)..(maxOf(a, b) + reach).toInt().coerceIn(-1, size - 1)
        for (y in range(segment.start.y, segment.end.y, height)) for (x in range(segment.start.x, segment.end.x, width))
            if (segment.distanceTo(PlanPixel(x + .5, y + .5)) <= reach) result[y * width + x] = 0
        return PlanRaster(width, height, result)
    }

    companion object {
        /** From here on, something was drawn: lighter than this is only the grain of the paper. */
        const val INK = 46
    }
}
