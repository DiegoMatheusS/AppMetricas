package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/** Turns the repeated, broken and crooked strokes that a line detector finds into angled walls. Everything in pixels. */
internal object AngledPlanWalls {
    /** Leaning less than this, a wall is read together with the horizontal or vertical ones. */
    const val MIN_LEAN = .14
    private const val LIMIT = 300

    fun isAngled(segment: PixelSegment): Boolean =
        segment.vector.let { minOf(abs(it.x), abs(it.y)) > it.length * MIN_LEAN }

    /** One segment for all the strokes along the same line. */
    fun merge(input: List<PixelSegment>, tolerance: Double): List<PixelSegment> {
        require(tolerance.isFinite() && tolerance > 0)
        val result = mutableListOf<PixelSegment>()
        val strokes = input.filter { it.vector.length > 5 && it.vector.length.isFinite() }.sortedByDescending { it.vector.length }
        for (stroke in strokes) {
            val index = result.indexOfFirst { continues(it, stroke, tolerance) }
            if (index >= 0) result[index] = joined(result[index], stroke) else if (result.size < LIMIT) result += stroke
        }
        return result
    }

    private fun continues(wall: PixelSegment, stroke: PixelSegment, tolerance: Double): Boolean {
        val line = wall.line ?: return false
        val direction = stroke.vector.unit() ?: return false
        if (abs(line.direction.cross(direction)) > .1) return false
        if (line.distanceTo(stroke.start) > tolerance || line.distanceTo(stroke.end) > tolerance) return false
        val places = listOf(stroke.start, stroke.end).map { line.direction.dot(it - line.origin) }
        return places.min() <= wall.vector.length + tolerance * 2 && places.max() >= -tolerance * 2
    }

    /** From the first to the last end of both, between the two lines and closer to the longer one. */
    private fun joined(wall: PixelSegment, stroke: PixelSegment): PixelSegment {
        val line = wall.line ?: return stroke
        val across = line.direction.normal()
        val ends = listOf(stroke.start, stroke.end)
        val shift = ends.map { across.dot(it - line.origin) }.average() *
            stroke.vector.length / (stroke.vector.length + wall.vector.length)
        val places = ends.map { line.direction.dot(it - line.origin) } + listOf(0.0, wall.vector.length)
        fun at(place: Double) = line.origin + line.direction * place + across * shift
        return PixelSegment(at(places.min()), at(places.max()))
    }

    /** An angled wall along the middle of its body, with how thick it is. */
    class Body(val segment: PixelSegment, val thickness: Double)

    /**
     * Moves [stroke] to the middle of the band of [mask] it runs along. Null when there is no such band: a wall
     * is equally thick from one end to the other, while a line across a table or a letter is not.
     */
    fun body(stroke: PixelSegment, mask: PlanRaster, maxThickness: Double): Body? {
        var segment = stroke
        var thickness = 0.0
        repeat(3) { round ->
            val line = segment.line ?: return null
            val across = line.direction.normal()
            val length = segment.vector.length
            val cuts = (0..length.toInt()).mapNotNull { place ->
                cut(mask, line.origin + line.direction * place.toDouble(), across, maxThickness)?.let { place.toDouble() to it }
            }
            if (cuts.size < length * .85) return null
            thickness = cuts.map { it.second.thickness }.median()
            val even = cuts.filter { abs(it.second.thickness - thickness) <= maxOf(2.0, thickness * .25) }
            if (even.size < cuts.size * (if (round == 0) .4 else .75)) return null
            val middle = even.map { it.first }.average()
            val center = even.map { it.second.center }.average()
            val spread = even.sumOf { (it.first - middle) * (it.first - middle) }
            val lean = if (spread > 0) even.sumOf { (it.first - middle) * (it.second.center - center) } / spread else 0.0
            fun at(place: Double) = line.origin + line.direction * place + across * (center + lean * (place - middle))
            segment = PixelSegment(at(0.0), at(length))
        }
        return Body(segment, thickness).takeIf { thickness <= maxThickness }
    }

    private class Cut(val center: Double, val thickness: Double)

    private fun cut(mask: PlanRaster, from: PlanPixel, across: PlanPixel, reach: Double): Cut? {
        fun on(step: Int): Boolean {
            val pixel = from + across * step.toDouble()
            return mask[pixel.x.toInt(), pixel.y.toInt()] != 0
        }
        val limit = reach.roundToInt()
        val nearest = (0..limit / 2).firstNotNullOfOrNull { step -> listOf(step, -step).firstOrNull(::on) } ?: return null
        var first = nearest
        var last = nearest
        while (nearest - first <= limit && on(first - 1)) first--
        while (last - nearest <= limit && on(last + 1)) last++
        return Cut((first + last) / 2.0, last - first + 1.0)
    }
}

private fun List<Double>.median() = if (isEmpty()) 0.0 else sorted()[size / 2]
