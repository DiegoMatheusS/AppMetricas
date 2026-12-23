package br.com.medidor.app.domain

import kotlin.math.max
import kotlin.math.min

/** A door or window seen from above: the hole from face to face, and the stretch of the wall line that it takes. */
internal class OpeningFootprint(val opening: PlanOpening, val corners: ConvexShape, val axis: PixelSegment) {
    /** The open leaves of a door and the arcs of their movement. */
    val leaves: List<List<PlanPixel>> = if (opening.type == OpeningType.WINDOW) emptyList() else {
        val along = axis.vector
        OpeningSymbol.lines(opening.type, opening.swing).map { line -> line.map { axis.start + along * it.x + along.normal() * it.y } }
    }
}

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
    val pieces: List<ConvexShape> = axes.indices.flatMap(::cut)

    /** Doors that open outward also need their place around the building. */
    private val corners = pieces.flatten() + axes.flatMap { listOf(it.start, it.end) } + openings.flatMap { it.leaves.flatten() }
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

    private fun cut(index: Int): List<ConvexShape> {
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
    fun outline(): List<PixelSegment> = pieces.visibleSides().flatten()

    companion object {
        /** In meters. The app does not ask for it, so every wall has the thickness of common masonry with plaster. */
        const val THICKNESS = .14
        private const val HALF = THICKNESS / 2

        /** Corners sharper than about 40 degrees would grow a spike. */
        private const val LONGEST_MITER = THICKNESS * 1.5

        /** Pieces of a millimeter are leftovers of rounding. */
        private const val SHORTEST = .001
    }
}
