package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Part of an image, in its pixels, covered by a mask; it may extend beyond the image. */
internal class MaskRegion(val left: Double, val top: Double, val width: Double, val height: Double) {
    init { require(width > 0 && height > 0) }

    companion object {
        fun whole(width: Int, height: Int) = MaskRegion(0.0, 0.0, width.toDouble(), height.toDouble())
    }
}

/**
 * How sure the segmentation is that each cell of a [region] belongs to the object: positive inside,
 * negative outside. The cells need not be square.
 */
internal class ObjectMask(val width: Int, val height: Int, val values: FloatArray, val region: MaskRegion) {
    init { require(width >= 8 && height >= 8 && values.size == width * height) }
}

/**
 * Turns a mask much coarser than the image into precise corners. Where the mask changes sign is
 * known to a fraction of a cell, and each corner is where the lines along two edges meet, so the
 * many cells of an edge average out.
 */
internal object MaskOutline {
    private const val SIMPLIFY = .025
    private const val MIN_CELLS = 40
    /** Part of an edge next to each corner, where the mask is rounded. */
    private const val CORNER = .12
    /** An edge that strays more than this part of a cell from a line is curved. */
    private const val STRAIGHT = .35
    private const val MIN_TURN = .3
    /** An object closer than this to the border of the image, relative to its size, may continue outside. */
    private const val BORDER = .006

    /** In pixels of the image. [trace] follows the visible edge point by point. */
    class Outline(val corners: List<Pair<Double, Double>>, val trace: List<Pair<Double, Double>>)

    /**
     * Outline of the part of the [mask] under the [touch]. Null when it reaches the border of the
     * image or of the mask, because its real edges are out of sight.
     */
    fun find(mask: ObjectMask, imageWidth: Int, imageHeight: Int, touch: Pair<Double, Double>): Outline? {
        val region = mask.region
        val scaleX = region.width / mask.width
        val scaleY = region.height / mask.height
        val part = part(mask, ((touch.first - region.left) / scaleX).toInt(), ((touch.second - region.top) / scaleY).toInt()) ?: return null
        val trace = trace(mask, part)?.map { (x, y) -> region.left + (x + .5) * scaleX to region.top + (y + .5) * scaleY } ?: return null
        val border = max(imageWidth, imageHeight) * BORDER
        if (trace.any { (x, y) -> x < border || y < border || x > imageWidth - border || y > imageHeight - border }) return null
        val length = trace.indices.sumOf { distance(trace[it], trace[(it + 1) % trace.size]) }
        val corners = simplified(trace, length * SIMPLIFY)
        if (corners.size !in 3..12) return null
        val cell = max(scaleX, scaleY)
        val lines = corners.indices.map { line(trace, corners[it], corners[(it + 1) % corners.size], cell) }
        return Outline(corners.indices.map { index ->
            val rough = trace[corners[index]]
            meeting(lines[(index + corners.size - 1) % corners.size], lines[index])
                ?.takeIf { distance(it, rough) <= cell * 4 } ?: rough
        }, trace)
    }

    /** Cells connected to the one at [column], [row], as a grid of the same size. */
    private fun part(mask: ObjectMask, column: Int, row: Int): BooleanArray? {
        val width = mask.width
        val height = mask.height
        if (column !in 0 until width || row !in 0 until height || mask.values[row * width + column] <= 0) return null
        val part = BooleanArray(mask.values.size)
        val cells = IntArray(mask.values.size)
        var count = 0
        fun visit(index: Int) {
            if (part[index] || mask.values[index] <= 0) return
            part[index] = true
            cells[count++] = index
        }
        visit(row * width + column)
        var next = 0
        while (next < count) {
            val index = cells[next++]
            val x = index % width
            val y = index / width
            if (x == 0 || y == 0 || x == width - 1 || y == height - 1) return null
            visit(index - 1); visit(index + 1); visit(index - width); visit(index + width)
        }
        return part.takeIf { count >= MIN_CELLS }
    }

    /** Walks around the outside of the [part]; holes inside it do not matter. */
    private fun trace(mask: ObjectMask, part: BooleanArray): List<Pair<Double, Double>>? {
        fun inside(x: Int, y: Int) = part[y * mask.width + x]
        val first = part.indexOf(true)
        val points = mutableListOf<Pair<Double, Double>>()
        var x = first % mask.width
        var y = first / mask.width
        // Direction from the cell to the outside, starting above the first cell and going clockwise.
        var outX = 0
        var outY = -1
        do {
            val here = mask.values[y * mask.width + x].toDouble()
            val beyond = mask.values[(y + outY) * mask.width + x + outX].toDouble().coerceAtMost(0.0)
            val share = if (here - beyond > 1e-9) (here / (here - beyond)).coerceIn(0.0, 1.0) else .5
            points += x + outX * share to y + outY * share
            val alongX = -outY
            val alongY = outX
            when {
                !inside(x + alongX, y + alongY) -> { outX = alongX; outY = alongY }
                inside(x + alongX + outX, y + alongY + outY) -> {
                    x += alongX + outX; y += alongY + outY
                    outX = -alongX; outY = -alongY
                }
                else -> { x += alongX; y += alongY }
            }
            if (points.size > mask.values.size) return null
        } while (x + y * mask.width != first || outX != 0 || outY != -1)
        return points
    }

    /** Positions in the closed [trace] that stay when smaller deviations than [tolerance] are dropped. */
    private fun simplified(trace: List<Pair<Double, Double>>, tolerance: Double): List<Int> {
        val start = trace.indices.maxBy { distance(trace[it], trace[0]) }
        val opposite = trace.indices.maxBy { distance(trace[it], trace[start]) }
        val kept = sortedSetOf(start, opposite)
        fun split(from: Int, to: Int) {
            val steps = (to - from + trace.size) % trace.size
            if (steps < 2) return
            val a = trace[from]
            val b = trace[to]
            val size = distance(a, b)
            var farthest = -1
            var most = tolerance
            for (step in 1 until steps) {
                val index = (from + step) % trace.size
                val p = trace[index]
                val away = if (size < 1e-9) distance(p, a)
                    else abs((p.first - a.first) * (b.second - a.second) - (p.second - a.second) * (b.first - a.first)) / size
                if (away > most) { most = away; farthest = index }
            }
            if (farthest < 0) return
            kept += farthest
            split(from, farthest)
            split(farthest, to)
        }
        split(start, opposite)
        split(opposite, start)
        // The starting points may lie in the middle of an edge.
        val corners = kept.toMutableList()
        var index = 0
        while (index < corners.size && corners.size > 3) {
            val before = trace[corners[(index + corners.size - 1) % corners.size]]
            val here = trace[corners[index]]
            val after = trace[corners[(index + 1) % corners.size]]
            val size = distance(before, after)
            val away = if (size < 1e-9) Double.MAX_VALUE else abs((here.first - before.first) * (after.second - before.second) -
                (here.second - before.second) * (after.first - before.first)) / size
            if (away <= tolerance) corners.removeAt(index) else index++
        }
        return corners
    }

    private class Line(val x: Double, val y: Double, val angle: Double)

    /** Straight line along the edge between two corners; null when the edge is curved or too short. */
    private fun line(trace: List<Pair<Double, Double>>, from: Int, to: Int, cell: Double): Line? {
        val steps = (to - from + trace.size) % trace.size
        val skip = max(1, (steps * CORNER).toInt())
        var points = (skip..steps - skip).map { trace[(from + it) % trace.size] }
        var line: Line? = null
        repeat(3) {
            if (points.size < 5) return null
            val x = points.sumOf { it.first } / points.size
            val y = points.sumOf { it.second } / points.size
            var xx = 0.0; var xy = 0.0; var yy = 0.0
            for (p in points) {
                val dx = p.first - x
                val dy = p.second - y
                xx += dx * dx; xy += dx * dy; yy += dy * dy
            }
            val found = Line(x, y, atan2(2 * xy, xx - yy) / 2)
            val errors = points.map { abs((it.first - x) * sin(found.angle) - (it.second - y) * cos(found.angle)) }
            val typical = errors.sorted()[errors.size / 2]
            if (typical > cell * STRAIGHT) return null
            line = found
            points = points.filterIndexed { index, _ -> errors[index] <= max(typical * 3, cell * .15) }
        }
        return line
    }

    private fun meeting(a: Line?, b: Line?): Pair<Double, Double>? {
        if (a == null || b == null) return null
        val turn = sin(b.angle - a.angle)
        if (abs(turn) < MIN_TURN) return null
        val along = ((b.x - a.x) * sin(b.angle) - (b.y - a.y) * cos(b.angle)) / turn
        return a.x + cos(a.angle) * along to a.y + sin(a.angle) * along
    }

    private fun distance(a: Pair<Double, Double>, b: Pair<Double, Double>) = hypot(a.first - b.first, a.second - b.second)
}
