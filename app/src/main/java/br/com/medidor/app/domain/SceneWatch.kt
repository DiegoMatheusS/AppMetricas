package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Tells when it is worth looking at the table again: the camera went to another part of it, or
 * something was put on it or taken away. While nothing changes, the phone can rest.
 */
internal class SceneWatch {
    private companion object {
        const val COLUMNS = 12
        const val ROWS = 16
        /** Part of the picture that the camera may move away. */
        const val MOVED = .08
        /** Difference of brightness that is not noise. */
        const val CHANGED = 16.0
        /** The edge of a piece that moves into another cell changes it by up to this much. */
        const val CONTRAST = 200.0
    }

    private var seen: DoubleArray? = null
    /** Everything that moved since the last look. */
    var move = PlaneMove.NONE
        private set

    fun follow(next: PlaneMove) { move = move.then(next) }

    /** Remembers the small picture of what is being looked at now. */
    fun looked(pixels: IntArray, width: Int, height: Int) {
        seen = brightness(pixels, width, height)
        move = PlaneMove.NONE
    }

    /** [longest] is the longest side of the pictures whose movement is followed. */
    fun changed(pixels: IntArray, width: Int, height: Int, longest: Int): Boolean {
        val before = seen ?: return true
        val away = move.distance(width * longest / max(width, height), height * longest / max(width, height)) / longest
        if (away > MOVED) return true
        val now = brightness(pixels, width, height)
        // The light of the whole picture may change by itself.
        val light = now.indices.map { now[it] - before[it] }.sorted()[now.size / 2]
        val expected = CHANGED + CONTRAST * min(1.0, away * ROWS)
        return now.indices.any { abs(now[it] - before[it] - light) > expected }
    }

    private fun brightness(pixels: IntArray, width: Int, height: Int): DoubleArray {
        val sum = DoubleArray(COLUMNS * ROWS)
        val count = IntArray(sum.size)
        for (y in 0 until height) for (x in 0 until width) {
            val at = y * ROWS / height * COLUMNS + x * COLUMNS / width
            val color = pixels[y * width + x]
            sum[at] += (299 * ((color ushr 16) and 255) + 587 * ((color ushr 8) and 255) + 114 * (color and 255)) / 1000.0
            count[at]++
        }
        return DoubleArray(sum.size) { sum[it] / max(1, count[it]) }
    }
}
