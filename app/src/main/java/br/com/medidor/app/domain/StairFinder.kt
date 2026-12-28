package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Finds the stairs of a plan drawn straight: thin lines of the same length, one after the other, as far apart as treads
 * are deep. [pixelsPerMeter] can be a guess, so the limits are wider than what is built.
 */
internal class StairFinder(private val ink: PlanRaster, private val pixelsPerMeter: Double) {
    private companion object {
        /** In meters. */
        val TREAD = 0.19..0.38
        val WIDTH = 0.6..3.2
        const val THICKEST = .09
        /** How far the ends of two treads may be from each other, and how much the depth of one may differ from the others. */
        const val UNEVEN_ENDS = .15
        const val UNEVEN_DEPTH = .12
        const val FEWEST = 6
        /** A line that is only partly drawn is still one: the pixels that may be missing at once. */
        const val GAP = 2
        /** Lines across the treads: the sides, a handrail and the arrow are fewer than the joints of a tiled floor. */
        const val MOST_ACROSS = 3
        const val BETWEEN = .6
    }

    private class Tread(val top: Int, var bottom: Int, val left: Int, val right: Int) {
        val y get() = (top + bottom) / 2.0
        val length get() = right - left
    }

    private class Flight(val treads: List<Tread>) {
        val left = treads.map { it.left }.sorted()[treads.size / 2].toDouble()
        val right = treads.map { it.right }.sorted()[treads.size / 2].toDouble()
        val top = treads.first().y
        val bottom = treads.last().y
        val area = (right - left) * (bottom - top)
    }

    /** Two opposite corners of the biggest flight, or null. */
    fun find(): PixelSegment? {
        val turned = ink.turned()
        val across = flight(ink, turned)
        val along = flight(turned, ink)
        return if (along == null || across != null && across.area >= along.area)
            across?.let { PixelSegment(PlanPixel(it.left, it.top), PlanPixel(it.right, it.bottom)) }
        else PixelSegment(PlanPixel(along.top, along.left), PlanPixel(along.bottom, along.right))
    }

    private fun flight(raster: PlanRaster, turned: PlanRaster): Flight? {
        val lines = lines(raster)
        val flights = lines.flatMapIndexed { index, first ->
            lines.subList(index + 1, lines.size).takeWhile { it.y - first.y <= TREAD.endInclusive * pixelsPerMeter }
                .filter { it.y - first.y >= TREAD.start * pixelsPerMeter && alike(first, it) }.mapNotNull { flight(lines, first, it) }
        }
        return flights.sortedByDescending { it.area }.firstOrNull { !isTiled(it, turned) }
    }

    private fun alike(a: Tread, b: Tread) = (UNEVEN_ENDS * pixelsPerMeter).let { abs(a.left - b.left) <= it && abs(a.right - b.right) <= it }

    /** The flight that goes on from two treads, at the same distance each time. */
    private fun flight(lines: List<Tread>, first: Tread, second: Tread): Flight? {
        val treads = mutableListOf(first, second)
        var steps = 1
        while (true) {
            val depth = (treads.last().y - first.y) / steps
            // An arrow or a word can hide one tread, but not two in a row.
            val (next, taken) = (1..2).firstNotNullOfOrNull { ahead ->
                val at = treads.last().y + depth * ahead
                lines.filter { abs(it.y - at) <= maxOf(1.0, depth * UNEVEN_DEPTH) && alike(first, it) }.minByOrNull { abs(it.y - at) }?.let { it to ahead }
            } ?: break
            treads += next
            steps += taken
        }
        if (treads.size < FEWEST) return null
        // Boards and hatches also have lines between those that were chosen.
        val between = lines.count { line -> line.y > first.y && line.y < treads.last().y && treads.none { abs(it.y - line.y) <= 2 } &&
            minOf(line.right, first.right) - maxOf(line.left, first.left) >= first.length * BETWEEN }
        return if (between > 1) null else Flight(treads)
    }

    /** Whether as many lines go across the treads as in a floor of tiles. */
    private fun isTiled(flight: Flight, turned: PlanRaster): Boolean {
        val inside = (UNEVEN_ENDS * pixelsPerMeter).roundToInt()
        var lines = 0
        var before = false
        for (x in flight.left.toInt() + inside..flight.right.toInt() - inside) {
            val rows = flight.top.toInt()..flight.bottom.toInt()
            val crosses = rows.count { turned[it, x] > PlanRaster.INK } >= rows.count() * .85
            if (crosses && !before) lines++
            before = crosses
        }
        return lines > MOST_ACROSS
    }

    /** Thin level lines from top to bottom, as long as a stair is wide. */
    private fun lines(raster: PlanRaster): List<Tread> {
        val shortest = (WIDTH.start * pixelsPerMeter).toInt()
        val longest = (WIDTH.endInclusive * pixelsPerMeter).toInt()
        val thickest = maxOf(3.0, THICKEST * pixelsPerMeter)
        val found = mutableListOf<Tread>()
        var open = listOf<Tread>()
        for (y in 0 until raster.height) {
            val now = mutableListOf<Tread>()
            var start = -1
            var last = -1
            fun close() {
                if (start >= 0 && last - start >= shortest) {
                    val same = open.firstOrNull { minOf(it.right, last) - maxOf(it.left, start) >= shortest / 2 }
                    if (same == null) now += Tread(y, y, start, last).also(found::add)
                    else { same.bottom = y; if (same !in now) now += same }
                }
                start = -1
            }
            for (x in 0 until raster.width) if (raster[x, y] > PlanRaster.INK) {
                if (start < 0 || x - last > GAP + 1) { close(); start = x }
                last = x
            }
            close()
            open = now
        }
        return found.filter { it.bottom - it.top + 1 <= thickest && it.length <= longest }
    }
}
