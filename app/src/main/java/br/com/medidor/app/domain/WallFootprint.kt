package br.com.medidor.app.domain

import kotlin.math.max
import kotlin.math.min

/** A door or window seen from above: the hole from face to face, and the stretch of the wall line that it takes. */
internal class OpeningFootprint(val opening: PlanOpening, val corners: List<PlanPixel>, val axis: PixelSegment)

/**
 * The walls of a floor seen from above, with their thickness, closed at the corners and interrupted by the openings.
 * Everything is in meters from the upper-left corner of the image, with y growing downwards.
 */
internal class WallFootprint(private val floor: PlanFloor, pixelsPerMeter: Double) {
    /** The line of each wall, in the order of the floor. */
    val axes: List<PixelSegment> = floor.walls.map(floor::segment)
        .map { PixelSegment(it.start * (1 / pixelsPerMeter), it.end * (1 / pixelsPerMeter)) }

    val openings: List<OpeningFootprint> = floor.openings.mapNotNull(::footprint)

    /** Convex pieces with four corners, which touch or overlap where walls meet. */
    val pieces: List<List<PlanPixel>> = axes.indices.flatMap(::cut)

    private val corners = pieces.flatten() + axes.flatMap { listOf(it.start, it.end) }
    val left = corners.minOf { it.x }
    val right = corners.maxOf { it.x }
    val top = corners.minOf { it.y }
    val bottom = corners.maxOf { it.y }

    private fun footprint(opening: PlanOpening): OpeningFootprint? {
        val range = FloorPlanMath.openingRange(floor, opening) ?: return null
        val wall = axes[opening.wallIndex]
        val direction = wall.vector.unit() ?: return null
        val axis = PixelSegment(wall.start + direction * range.start, wall.start + direction * range.endInclusive)
        val from = across(axis.start, direction)
        val to = across(axis.end, direction)
        return OpeningFootprint(opening, listOf(from.first, to.first, to.second, from.second), axis)
    }

    /** The points on both faces of a wall beside [point], first the one on the side of the normal. */
    private fun across(point: PlanPixel, direction: PlanPixel): Pair<PlanPixel, PlanPixel> {
        val side = direction.normal() * HALF
        return point + side to point - side
    }

    private fun cut(index: Int): List<List<PlanPixel>> {
        val wall = axes[index]
        val direction = wall.vector.unit() ?: return emptyList()
        fun along(point: PlanPixel) = (point - wall.start).dot(direction)
        val gaps = openings.filter { it.opening.wallIndex == index }.sortedBy { along(it.axis.start) }
        // The slanted end of a corner cannot go past the first opening, nor past the other end of a short wall.
        val firstLimit = gaps.firstOrNull()?.let { along(it.axis.start) } ?: (wall.vector.length / 2)
        val lastLimit = gaps.lastOrNull()?.let { along(it.axis.end) } ?: (wall.vector.length / 2)
        val start = miter(index, WallEnd.START)?.takeIf { max(along(it.first), along(it.second)) <= firstLimit }
            ?: across(wall.start - direction * overlap(index, WallEnd.START), direction)
        val end = miter(index, WallEnd.END)?.takeIf { min(along(it.first), along(it.second)) >= lastLimit }
            ?: across(wall.end + direction * overlap(index, WallEnd.END), direction)

        val from = listOf(start) + gaps.map { across(it.axis.end, direction) }
        val to = gaps.map { across(it.axis.start, direction) } + listOf(end)
        return from.zip(to).filter { (a, b) ->
            along(b.first) - along(a.first) > SHORTEST && along(b.second) - along(a.second) > SHORTEST
        }.map { (a, b) -> listOf(a.first, b.first, b.second, a.second) }
    }

    private fun joined(index: Int, end: WallEnd) = WallEditing.joinedAt(floor, index, end) - index

    /** Where several walls meet, each goes on to the outer face of the others. Otherwise a notch would show. */
    private fun overlap(index: Int, end: WallEnd) = if (joined(index, end).isEmpty()) 0.0 else HALF

    /** Two walls that form a corner end exactly where their faces cross, whatever the angle. */
    private fun miter(index: Int, end: WallEnd): Pair<PlanPixel, PlanPixel>? {
        val (other, otherEnd) = joined(index, end).entries.singleOrNull() ?: return null
        val own = away(index, end) ?: return null
        val next = away(other, otherEnd) ?: return null
        fun crossing(side: Double) = PixelLine(own.origin + own.direction.normal() * side, own.direction)
            .intersection(PixelLine(next.origin - next.direction.normal() * side, next.direction))
            ?.takeIf { it.distanceTo(own.origin) <= LONGEST_MITER }
        val left = crossing(HALF) ?: return null
        val right = crossing(-HALF) ?: return null
        return if (end == WallEnd.START) left to right else right to left
    }

    /** The wall as a line that leaves its corner. */
    private fun away(index: Int, end: WallEnd): PixelLine? = axes[index].let {
        if (end == WallEnd.START) it.line else PixelSegment(it.end, it.start).line
    }

    /** The visible faces of the walls, without the lines hidden where walls meet. */
    fun outline(): List<PixelSegment> = pieces.flatMapIndexed { index, piece ->
        val center = center(piece)
        sides(piece).flatMap { side ->
            val normal = side.vector.unit()?.normal() ?: return@flatMap emptyList()
            val outward = normal * (if (normal.dot(center - side.start) > 0) -SKIN else SKIN)
            val hidden = pieces.flatMapIndexed { other, shape ->
                if (other == index) emptyList()
                else listOfNotNull(
                    covered(PixelSegment(side.start + outward, side.end + outward), shape),
                    // When two walls share a face, only the first one draws it.
                    if (other < index) covered(PixelSegment(side.start - outward, side.end - outward), shape) else null
                )
            }
            uncovered(side, hidden)
        }
    }

    /** The part of a segment inside a convex shape, as fractions of its length. */
    private fun covered(segment: PixelSegment, shape: List<PlanPixel>): ClosedFloatingPointRange<Double>? {
        val center = center(shape)
        var from = 0.0
        var to = 1.0
        for (side in sides(shape)) {
            val normal = side.vector.normal().let { if (it.dot(center - side.start) < 0) it * -1.0 else it }
            val a = (segment.start - side.start).dot(normal)
            val b = (segment.end - side.start).dot(normal)
            if (a <= 0 && b <= 0) return null
            if (a < 0) from = max(from, a / (a - b)) else if (b < 0) to = min(to, a / (a - b))
        }
        return if (to > from) from..to else null
    }

    private fun uncovered(segment: PixelSegment, hidden: List<ClosedFloatingPointRange<Double>>): List<PixelSegment> {
        val visible = mutableListOf<PixelSegment>()
        var from = 0.0
        for (range in hidden.sortedBy { it.start } + listOf(1.0..1.0)) {
            val part = PixelSegment(segment.at(from), segment.at(min(range.start, 1.0)))
            if (range.start > from && part.vector.length > SHORTEST) visible += part
            from = max(from, range.endInclusive)
        }
        return visible
    }

    private fun sides(shape: List<PlanPixel>) = shape.indices.map { PixelSegment(shape[it], shape[(it + 1) % shape.size]) }
    private fun center(shape: List<PlanPixel>) = shape.reduce(PlanPixel::plus) * (1.0 / shape.size)

    companion object {
        const val THICKNESS = Architect3dGeometry.WALL_THICKNESS
        private const val HALF = THICKNESS / 2

        /** Corners sharper than about 40 degrees would grow a spike. */
        private const val LONGEST_MITER = THICKNESS * 1.5

        /** Pieces of a millimeter are leftovers of rounding. */
        private const val SHORTEST = .001

        /** How far from a face to look when asking what is on each side of it. */
        private const val SKIN = .0001
    }
}
