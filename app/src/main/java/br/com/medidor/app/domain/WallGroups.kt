package br.com.medidor.app.domain

/** Tells the walls of the building from whatever else was taken for one, by what touches what. */
internal class WallGroups(private val pixelsPerMeter: Double) {
    private fun px(meters: Double) = meters * pixelsPerMeter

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
        fun surrounds(other: Group) = left < other.left && right > other.right && top < other.top && bottom > other.bottom
    }
}
