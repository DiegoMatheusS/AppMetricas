package br.com.medidor.app.domain

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * A room captured by the camera as the plan of a floor. The editor works over an image, so the room gets a sheet
 * with one meter of space around it and a square for each meter.
 */
object RoomFloor {
    private const val MARGIN_METERS = 1.0
    private const val LONGEST_SIDE = 1600.0

    /** Small rooms do not need more than half a centimeter for each pixel. */
    private const val FINEST = 200.0
    private const val ROUNDING = .001

    /**
     * Replaces the plan of [floor], keeping its title and position. The scanned corners become the lines of the walls, so every
     * length and the area stay as they were measured, with the doors and windows in their places. The image still has to be
     * drawn and set.
     */
    fun convert(room: RoomShape, name: String, floor: PlanFloor): PlanFloor {
        val left = room.corners.minOf { it.x } - MARGIN_METERS
        val top = room.corners.minOf { it.z } - MARGIN_METERS
        val width = room.corners.maxOf { it.x } + MARGIN_METERS - left
        val height = room.corners.maxOf { it.z } + MARGIN_METERS - top
        val scale = minOf(LONGEST_SIDE / maxOf(width, height), FINEST)
        val imageWidth = ceil(width * scale).toInt()
        val imageHeight = ceil(height * scale).toInt()
        fun place(point: RoomPoint) = PlanPoint(((point.x - left) * scale / imageWidth).toFloat().coerceIn(0f, 1f),
            ((point.z - top) * scale / imageHeight).toFloat().coerceIn(0f, 1f))

        val longest = room.walls.maxBy { (a, b) -> a.distanceTo(b) }
        val drawn = floor.copy(
            imageFile = null, imageWidth = imageWidth, imageHeight = imageHeight, sheetWidthCm = null, scaleEstimated = false,
            alignmentPoint = null, secondAlignmentPoint = null, openings = emptyList(), roomNames = emptyList(),
            knownMeters = longest.first.distanceTo(longest.second),
            referenceStart = place(longest.first), referenceEnd = place(longest.second),
            wallHeightMeters = (room.height * 100).roundToInt() / 100.0,
            walls = room.walls.map { (a, b) -> PlanWall(place(a), place(b)) }
        )
        val named = PlanRooms.find(drawn).all.maxByOrNull { it.areaM2 }?.let { PlanRooms.rename(drawn, it, name) } ?: drawn
        return room.openings.fold(named) { plan, opening ->
            val next = placed(plan, room.wallLengths[opening.wall], opening)
            // The plan has no place for one window above another.
            if (FloorPlanMath.canAddOpening(plan, next)) plan.copy(openings = plan.openings + next) else plan
        }
    }

    /** The walls of the plan are rounded, so an opening from side to side or up to the ceiling has to shrink a little. */
    private fun placed(plan: PlanFloor, wallLength: Double, opening: RoomOpening): PlanOpening {
        val start = opening.start.coerceAtLeast(ROUNDING)
        val end = opening.end.coerceAtMost(wallLength - ROUNDING)
        return PlanOpening(opening.wall, opening.type, (start + end) / 2 / wallLength, end - start, opening.sill,
            opening.height.coerceAtMost(plan.wallHeightMeters - opening.sill))
    }

    /** Where to draw the lines of the squares, in pixels: first the vertical ones, then the horizontal ones. */
    fun grid(floor: PlanFloor): Pair<List<Float>, List<Float>> {
        val meter = FloorPlanMath.pixelsPerMeter(floor) ?: return emptyList<Float>() to emptyList()
        fun lines(size: Int) = generateSequence(1) { it + 1 }.map { (it * meter).toFloat() }.takeWhile { it < size }.toList()
        return lines(floor.imageWidth) to lines(floor.imageHeight)
    }
}
