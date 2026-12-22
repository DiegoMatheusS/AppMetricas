package br.com.medidor.app.domain

import kotlin.math.abs

enum class SnapKind(val label: String) {
    CORNER("Encaixou no canto"),
    WALL("Encostou na parede"),
    STRAIGHT("Parede reta"),
    FREE("")
}

/** [guides] are the points the result is lined up with, so the screen can show why it snapped. */
data class SnappedPoint(val point: PlanPoint, val kind: SnapKind, val guides: List<PlanPoint> = emptyList())

/**
 * Turns an imprecise touch into the point the user most likely meant: an existing corner first,
 * then the place where two alignments meet, then a single alignment.
 */
object WallSnapping {
    /** About four degrees: long walls straighten even when the finger is outside the touch tolerance. */
    private const val STRAIGHT_SLOPE = .07

    private class Guide(val line: PixelLine, val anchor: PlanPoint, val reach: Double)
    private class Candidate(val pixel: PlanPixel, val kind: SnapKind, val guides: List<PlanPoint>)

    /**
     * [tolerance] is in image pixels. [anchors] are the other ends of the walls that will meet at the point.
     * Walls in [ignored] move together with the point, so it must not snap to them.
     */
    fun snap(
        floor: PlanFloor,
        touch: PlanPoint,
        tolerance: Double,
        anchors: List<PlanPoint> = emptyList(),
        ignored: Set<Int> = emptySet()
    ): SnappedPoint {
        val free = SnappedPoint(touch, SnapKind.FREE)
        if (floor.imageWidth <= 0 || floor.imageHeight <= 0 || !tolerance.isFinite() || tolerance <= 0) return free
        val target = floor.pixel(touch)
        val walls = floor.walls.filterIndexed { index, _ -> index !in ignored }
        val corners = walls.flatMap { listOf(it.start, it.end) }.distinct() - anchors.toSet()

        corners.minByOrNull { floor.pixel(it).distanceTo(target) }
            ?.takeIf { floor.pixel(it).distanceTo(target) <= tolerance }
            ?.let { return SnappedPoint(it, SnapKind.CORNER) }

        val segments = walls.map(floor::segment).filter { it.distanceTo(target) <= tolerance }
        val guides = anchors.flatMap { guidesFrom(floor, walls, it, target, tolerance) }
        val meetings = meetings(floor, guides, segments, corners, target, tolerance)
        val single = segments.map { Candidate(it.nearestTo(target), SnapKind.WALL, emptyList()) } +
            guides.map { Candidate(it.line.nearestTo(target), SnapKind.STRAIGHT, listOf(it.anchor)) }
        return closest(floor, meetings, target) ?: closest(floor, single, target) ?: free
    }

    private fun closest(floor: PlanFloor, candidates: List<Candidate>, target: PlanPixel): SnappedPoint? =
        candidates.sortedBy { it.pixel.distanceTo(target) }.firstNotNullOfOrNull { candidate ->
            floor.pointAt(candidate.pixel)?.let { SnappedPoint(it, candidate.kind, candidate.guides) }
        }

    /** Horizontal, vertical, and in line with or square to the walls that already reach the anchor. */
    private fun guidesFrom(
        floor: PlanFloor, walls: List<PlanWall>, anchor: PlanPoint, target: PlanPixel, tolerance: Double
    ): List<Guide> {
        val origin = floor.pixel(anchor)
        val reach = maxOf(tolerance, origin.distanceTo(target) * STRAIGHT_SLOPE)
        val joined = walls.map(floor::segment).filter { it.distanceTo(origin) <= floor.joinReach }
            .mapNotNull { it.vector.unit() }
        return (listOf(PlanPixel(1.0, 0.0), PlanPixel(0.0, 1.0)) + joined.flatMap { listOf(it, it.normal()) })
            .map { Guide(PixelLine(origin, it), anchor, reach) }
            .filter { it.line.distanceTo(target) <= reach }
    }

    private fun meetings(
        floor: PlanFloor, guides: List<Guide>, segments: List<PixelSegment>, corners: List<PlanPoint>,
        target: PlanPixel, tolerance: Double
    ): List<Candidate> {
        val result = mutableListOf<Candidate>()
        guides.forEachIndexed { index, guide ->
            val limit = guide.reach * 1.5
            guides.drop(index + 1).filter { it.anchor != guide.anchor }.forEach { other ->
                guide.line.intersection(other.line)?.takeIf { it.distanceTo(target) <= limit }
                    ?.let { result += Candidate(it, SnapKind.STRAIGHT, listOf(guide.anchor, other.anchor)) }
            }
            segments.forEach { segment ->
                segment.line?.let(guide.line::intersection)
                    ?.takeIf { it.distanceTo(target) <= limit && segment.distanceTo(it) < 1.0 }
                    ?.let { result += Candidate(it, SnapKind.WALL, listOf(guide.anchor)) }
            }
            // Ending level with another corner is what lets the last wall of a room close it exactly.
            corners.forEach { corner ->
                val level = guide.line.nearestTo(floor.pixel(corner))
                val along = abs((level - target).dot(guide.line.direction))
                if (along <= tolerance / 2)
                    result += Candidate(level, SnapKind.STRAIGHT, listOf(guide.anchor, corner))
            }
        }
        return result
    }
}
