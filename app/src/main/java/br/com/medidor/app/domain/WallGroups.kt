package br.com.medidor.app.domain

import kotlin.math.abs

/** Tells the walls of the building from the frame of the sheet, dimension lines and furniture by what touches what. */
internal class WallGroups(private val pixelsPerMeter: Double) {
    private fun px(meters: Double) = meters * pixelsPerMeter

    /**
     * The rectangle drawn around the whole sheet, or several of them. Unlike the outer walls it has no door, so
     * every side is one single line, and it is not at the distance of the other side of a wall.
     */
    fun frame(lines: List<PixelSegment>): Set<Int> {
        val rest = groups(lines, px(.1)).toMutableList()
        val frames = mutableSetOf<Int>()
        while (true) {
            val frame = rest.firstOrNull { it.isClosed && isFrame(it, rest) } ?: return frames
            rest -= frame
            frames += frame.walls
        }
    }

    private fun isFrame(frame: Group, all: List<Group>): Boolean {
        val inside = all.filter { it !== frame && frame.surrounds(it) }
        if (inside.sumOf { it.walls.size } < 4) return false
        val plan = inside.reduce(Group::with)
        // A house is not the frame of its furniture.
        return plan.length > frame.length * .5 && plan.area > frame.area * .15 && frame.marginAround(plan) > px(.45)
    }

    /** Something closed and small, such as a sink, also has narrow sides; a wall always leads somewhere. */
    fun smallObjects(walls: List<PixelSegment>): Set<Int> =
        groups(walls, px(.12)).filter { it.walls.size >= 3 && it.span < px(1.3) || it.walls.size == 2 && it.span < px(1.0) }
            .flatMap { it.walls }.toSet()

    /** The walls of a building touch each other; whatever is left forms other groups or stands alone. */
    fun building(walls: List<PixelSegment>): List<Int> {
        val groups = groups(walls, px(.3)).filter { it.walls.size >= 3 || it.length > px(4.0) }
        val inner = groups.filter { outer ->
            groups.none { it !== outer && it.walls.size >= 4 && outer.surrounds(it) && it.area > outer.area * .2 }
        }
        val main = inner.maxByOrNull { it.length } ?: return emptyList()
        return inner.filter { it.length >= main.length * .25 && it.walls.size >= 3 || it === main }.flatMap { it.walls }.sorted()
    }

    private fun groups(walls: List<PixelSegment>, reach: Double): List<Group> {
        val group = IntArray(walls.size) { it }
        fun root(index: Int): Int { var at = index; while (group[at] != at) at = group[at]; return at }
        for (a in walls.indices) for (b in 0 until a) if (touches(walls[a], walls[b], reach)) group[root(a)] = root(b)
        return walls.indices.groupBy(::root).values.map { Group(it, it.map(walls::get)) }
    }

    private fun touches(a: PixelSegment, b: PixelSegment, reach: Double): Boolean =
        a.distanceTo(b.start) <= reach || a.distanceTo(b.end) <= reach || b.distanceTo(a.start) <= reach || b.distanceTo(a.end) <= reach ||
            a.line?.let { line -> b.line?.let(line::intersection) }?.let { a.distanceTo(it) < 1 && b.distanceTo(it) < 1 } == true

    private class Group(val walls: List<Int>, private val segments: List<PixelSegment>) {
        val length = segments.sumOf { it.vector.length }
        private val left = segments.minOf { minOf(it.start.x, it.end.x) }
        private val right = segments.maxOf { maxOf(it.start.x, it.end.x) }
        private val top = segments.minOf { minOf(it.start.y, it.end.y) }
        private val bottom = segments.maxOf { maxOf(it.start.y, it.end.y) }
        val span get() = maxOf(right - left, bottom - top)
        val area get() = (right - left) * (bottom - top)
        fun with(other: Group) = Group(walls + other.walls, segments + other.segments)
        fun surrounds(other: Group) = left < other.left && right > other.right && top < other.top && bottom > other.bottom

        /** On the side where there is most of it. */
        fun marginAround(other: Group) = maxOf(other.left - left, right - other.right, other.top - top, bottom - other.bottom)

        /** A single line goes along each one of the four sides. */
        val isClosed: Boolean get() {
            val slack = span * .03
            fun side(place: (PlanPixel) -> Double, at: Double, size: Double) = segments.any {
                abs(place(it.start) - at) <= slack && abs(place(it.end) - at) <= slack && it.vector.length >= size * .95
            }
            return side(PlanPixel::y, top, right - left) && side(PlanPixel::y, bottom, right - left) &&
                side(PlanPixel::x, left, bottom - top) && side(PlanPixel::x, right, bottom - top)
        }
    }
}
