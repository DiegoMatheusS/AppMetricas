package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What an edge looks like: the brightness across it at several places. It finds the same edge in the
 * next image among others that are parallel to it, such as the joints of a floor or the sides of a
 * shelf, even when its distance is not known yet.
 */
internal class EdgeLook private constructor(private val places: List<FloatArray?>) {
    /** How far the edge moved sideways at each of its ends, in pixels. */
    class Shift(val a: Double, val b: Double) {
        fun at(part: Double) = a + (b - a) * part
    }

    fun reversed() = EdgeLook(places.asReversed().map { it?.reversedArray() })

    /**
     * Looks for it around the [expected] place, up to [reach] pixels to each side. Null when it is not
     * there or when there is more than one place like it.
     */
    fun find(expected: ImageEdge, width: Int, height: Int, reach: Double, luma: (x: Int, y: Int) -> Int): Shift? {
        val scale = scale(width, height)
        val most = max(2, ceil(reach / scale).toInt())
        val options = 2 * most + 1
        // How different each place is from what it was, for every shift.
        val different = places.mapIndexed { index, before ->
            if (before == null) return@mapIndexed null
            val now = across(expected, part(index), HALF + most, scale, width, height, luma) ?: return@mapIndexed null
            FloatArray(options) { shift ->
                var sum = 0f
                for (k in before.indices) sum += abs(before[k] - now[k + shift]).coerceAtMost(MOST_DIFFERENT)
                sum / before.size
            }
        }
        val used = different.indices.filter { different[it] != null }
        if (used.size < PLACES / 2) return null
        val tilt = max(2, (most * MOST_TILT).toInt())
        val best = FloatArray(options * 2 - 1) { Float.MAX_VALUE }
        val ends = IntArray(best.size)
        for (a in 0 until options) for (b in max(0, a - tilt)..(a + tilt).coerceAtMost(options - 1)) {
            var sum = 0f
            for (index in used) sum += checkNotNull(different[index])[(a + (b - a) * part(index)).roundToInt()]
            // Between places that look the same, the expected one.
            val cost = sum / used.size + AWAY * abs(a + b - 2 * most) / (2 * most) + abs(a - b) * TILTED
            if (cost < best[a + b]) { best[a + b] = cost; ends[a + b] = a }
        }
        val found = best.indices.minBy { best[it] }
        if (best[found] > DIFFERENT) return null
        val other = best.indices.filter { abs(it - found) > APART * 2 }.minOfOrNull { best[it] } ?: Float.MAX_VALUE
        if (other < best[found] + max(CLEARLY, best[found] * CLEARLY_PART)) return null
        return Shift((ends[found] - most) * scale, (found - ends[found] - most) * scale)
    }

    /**
     * The longest part of the [line], from 0 to 1, where the image still looks like this edge. Something
     * in front of an edge, such as a box on a tiled floor, hides a part of it.
     */
    fun visible(line: ImageEdge, width: Int, height: Int, luma: (x: Int, y: Int) -> Int): ClosedFloatingPointRange<Double>? {
        val scale = scale(width, height)
        val usual = FloatArray(HALF * 2 + 1)
        for (place in places) if (place != null) for (k in usual.indices) usual[k] += place[k]
        normalize(usual) ?: return null
        val count = (line.length / (STEP * scale)).roundToInt().coerceIn(4, 200)
        val alike = BooleanArray(count) { index ->
            val now = across(line, (index + .5) / count, HALF + OFF, scale, width, height, luma) ?: return@BooleanArray false
            (0..2 * OFF).any { from -> alike(usual, now, from) }
        }
        var best: IntRange? = null
        var start = -1
        var last = -1
        for (index in 0 until count) if (alike[index]) {
            if (start < 0 || index - last > GAP) start = index
            last = index
            if (best == null || last - start > best.last - best.first) best = start..last
        }
        return best?.takeIf { (it.last - it.first + 1) * STEP >= SHORTEST_PART }
            ?.let { it.first / count.toDouble()..(it.last + 1) / count.toDouble() }
    }

    private fun alike(usual: FloatArray, now: FloatArray, from: Int): Boolean {
        val part = now.copyOfRange(from, from + usual.size)
        normalize(part) ?: return false
        var sum = 0f
        for (k in usual.indices) sum += usual[k] * part[k]
        return sum > ALIKE
    }

    /** Leaves only the shape of the profile: without its average brightness and its contrast. */
    private fun normalize(values: FloatArray): FloatArray? {
        val mean = values.sum() / values.size
        for (k in values.indices) values[k] -= mean
        val size = sqrt(values.sumOf { (it * it).toDouble() }).toFloat()
        if (size < 1f) return null
        for (k in values.indices) values[k] /= size
        return values
    }

    companion object {
        /** Pixels between the places of a line that are compared, and the most in a row that may be different. */
        private const val STEP = 4
        private const val GAP = 4
        private const val SHORTEST_PART = 16
        /** An edge may be drawn this many pixels aside. */
        private const val OFF = 3
        private const val ALIKE = .6f
        private const val PLACES = 9
        /** Pixels to each side of the edge, in an image with the usual size. */
        private const val HALF = 7
        /** Something in front of a part of the edge must not hide that the rest is the same. */
        private const val MOST_DIFFERENT = 45f
        private const val DIFFERENT = 18f
        /** Two places farther apart than this are different ones. */
        private const val APART = 3
        private const val CLEARLY = 1.2f
        private const val CLEARLY_PART = .15f
        private const val AWAY = 2f
        private const val MOST_TILT = .4
        private const val TILTED = .1f

        private fun part(index: Int) = (index + .5) / PLACES
        private fun scale(width: Int, height: Int) = max(width, height) / 640.0

        fun of(edge: ImageEdge, width: Int, height: Int, luma: (x: Int, y: Int) -> Int) =
            EdgeLook(List(PLACES) { across(edge, part(it), HALF, scale(width, height), width, height, luma) })

        /** Brightness across the edge, in the direction in which [ImageEdge.aside] grows; null when it leaves the image. */
        private fun across(edge: ImageEdge, part: Double, half: Int, scale: Double, width: Int, height: Int, luma: (x: Int, y: Int) -> Int): FloatArray? {
            val x = edge.ax + (edge.bx - edge.ax) * part
            val y = edge.ay + (edge.by - edge.ay) * part
            if (x < 0 || y < 0 || x >= width || y >= height) return null
            val stepX = (edge.by - edge.ay) / edge.length * scale
            val stepY = -(edge.bx - edge.ax) / edge.length * scale
            return FloatArray(half * 2 + 1) {
                luma((x + stepX * (it - half)).toInt().coerceIn(0, width - 1), (y + stepY * (it - half)).toInt().coerceIn(0, height - 1)).toFloat()
            }
        }
    }
}
