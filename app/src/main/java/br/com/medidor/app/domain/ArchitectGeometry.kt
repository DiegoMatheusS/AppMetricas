package br.com.medidor.app.domain

import kotlin.math.hypot

/**
 * Geometry of a photographed floor plan. The image must be orthogonal (top-down)
 * and the reference/walls must be on the same flat surface. Otherwise the lengths
 * and the preview are approximations, not engineering measurements.
 */
data class PlanPoint(val x: Float, val y: Float) {
    init {
        require(x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f)
    }
}

data class PlanWall(val start: PlanPoint, val end: PlanPoint)

/** The stairs, by two opposite corners. They are in the same place on the floors that they join. */
data class PlanStair(val from: PlanPoint, val to: PlanPoint)

enum class OpeningType(val label: String) {
    DOOR("Porta"), WINDOW("Janela")
}

data class PlanOpening(
    val wallIndex: Int,
    val type: OpeningType,
    val centerFraction: Double,
    val widthMeters: Double,
    val sillMeters: Double,
    val heightMeters: Double,
    /** Null for a window, and for a door when nobody said how it opens. */
    val swing: DoorSwing? = null
)

data class PlanFloor(
    val title: String,
    val imageFile: String? = null,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val knownMeters: Double = 4.0,
    val referenceStart: PlanPoint? = null,
    val referenceEnd: PlanPoint? = null,
    val wallHeightMeters: Double = 2.7,
    val walls: List<PlanWall> = emptyList(),
    val openings: List<PlanOpening> = emptyList(),
    val offsetXMeters: Double = 0.0,
    val offsetYMeters: Double = 0.0,
    val rotationDegrees: Double = 0.0,
    /** Where the front of the building is in the image. Floors are put one over the other by it. */
    val front: PlanSide? = null,
    /** Real width of the paper shown edge to edge in the image; null when the image was not cropped. */
    val sheetWidthCm: Double? = null,
    /** The scale was guessed from the usual size of doors and walls, not from a measure that someone knows. */
    val scaleEstimated: Boolean = false,
    val roomNames: List<RoomName> = emptyList(),
    /** The place over the floor below was chosen by a person, and the app does not change it when the project is opened. */
    val movedByHand: Boolean = false,
    val stair: PlanStair? = null
) {
    val calibrated: Boolean get() = FloorPlanMath.pixelsPerMeter(this) != null
}

data class ArchitectPlan(
    val floors: List<PlanFloor> = listOf(PlanFloor("Térreo")),
    val selectedFloor: Int = 0
) {
    /** What the plan of the floor above the last one starts from. */
    fun nextFloor() = PlanFloor(titleOf(floors.size), wallHeightMeters = floors.last().wallHeightMeters)

    /** Without the floor [index]. The ones above it go down, and so do their numbers. The last floor left cannot go. */
    fun without(index: Int): ArchitectPlan =
        if (floors.size < 2 || index !in floors.indices) this
        else numbered(floors.filterIndexed { at, _ -> at != index }, (index - 1).coerceAtLeast(0))

    /** With [floor] back at [index], and open. */
    fun with(index: Int, floor: PlanFloor): ArchitectPlan {
        val at = index.coerceAtMost(floors.size)
        return numbered(floors.take(at) + floor + floors.drop(at), at)
    }

    private fun numbered(next: List<PlanFloor>, selected: Int) =
        ArchitectPlan(next.mapIndexed { at, floor -> if (NUMBERED.matches(floor.title)) floor.copy(title = titleOf(at)) else floor }, selected)

    companion object {
        const val MAX_FLOORS = 6
        private val NUMBERED = Regex("Térreo|\\d+º andar")
        private fun titleOf(index: Int) = if (index == 0) "Térreo" else "${index + 1}º andar"
    }
}

object FloorPlanMath {
    fun pointDistancePx(a: PlanPoint, b: PlanPoint, width: Int, height: Int): Double {
        require(width > 0 && height > 0)
        return hypot((a.x - b.x).toDouble() * width, (a.y - b.y).toDouble() * height)
    }

    /** Null = invalid scale; avoid outputting misleading measurements. */
    fun pixelsPerMeter(floor: PlanFloor): Double? {
        val a = floor.referenceStart ?: return null
        val b = floor.referenceEnd ?: return null
        if (floor.imageWidth <= 0 || floor.imageHeight <= 0 ||
            !floor.knownMeters.isFinite() || floor.knownMeters <= 0.0) return null
        val pixels = pointDistancePx(a, b, floor.imageWidth, floor.imageHeight)
        return if (pixels > 1.0) pixels / floor.knownMeters else null
    }

    fun wallLengthMeters(floor: PlanFloor, wall: PlanWall): Double? =
        pixelsPerMeter(floor)?.let { pxPerMeter ->
            pointDistancePx(wall.start, wall.end, floor.imageWidth, floor.imageHeight) / pxPerMeter
        }

    fun totalWallMeters(floor: PlanFloor): Double? {
        if (!floor.calibrated) return null
        return floor.walls.sumOf { wallLengthMeters(floor, it) ?: 0.0 }
    }

    fun openingRange(floor: PlanFloor, opening: PlanOpening): ClosedFloatingPointRange<Double>? {
        val wall = floor.walls.getOrNull(opening.wallIndex) ?: return null
        val length = wallLengthMeters(floor, wall) ?: return null
        if (!length.isFinite() || length <= 0.0 || !opening.centerFraction.isFinite() ||
            !opening.widthMeters.isFinite() || opening.widthMeters <= 0.0 ||
            opening.widthMeters >= length ||
            opening.centerFraction !in 0.0..1.0 ||
            !opening.sillMeters.isFinite() || opening.sillMeters < 0.0 ||
            !opening.heightMeters.isFinite() || opening.heightMeters <= 0.0 ||
            !floor.wallHeightMeters.isFinite() || floor.wallHeightMeters <= 0.0 ||
            opening.sillMeters + opening.heightMeters > floor.wallHeightMeters + 1e-6
        ) return null
        if (opening.type == OpeningType.DOOR && opening.sillMeters > 1e-6) return null
        val center = length * opening.centerFraction
        val start = center - opening.widthMeters / 2
        val end = center + opening.widthMeters / 2
        if (start < -1e-6 || end > length + 1e-6) return null
        return start.coerceAtLeast(0.0)..end.coerceAtMost(length)
    }

    /** Allow apertures on one wall only when their horizontal spans do not overlap. */
    fun canAddOpening(floor: PlanFloor, opening: PlanOpening): Boolean {
        val range = openingRange(floor, opening) ?: return false
        return floor.openings.none { existing ->
            if (existing.wallIndex != opening.wallIndex) return@none false
            val other = openingRange(floor, existing) ?: return@none false
            range.start < other.endInclusive - 1e-6 && other.start < range.endInclusive - 1e-6
        }
    }

    /** Image normalized point into rough world x/y coordinates in meters. */
    fun worldPointMeters(floor: PlanFloor, point: PlanPoint): Pair<Double, Double>? {
        val pxPerMeter = pixelsPerMeter(floor) ?: return null
        return (point.x.toDouble() * floor.imageWidth / pxPerMeter) to
            (point.y.toDouble() * floor.imageHeight / pxPerMeter)
    }
}

/** The outline of the stairs and the two lines between its corners, to be drawn over the plan. Straight with its walls. */
internal fun PlanFloor.stairLines(): List<PlanWall> {
    val (from, to) = stair?.let { pixel(it.from) to pixel(it.to) } ?: return emptyList()
    val tilt = PlanTilt.degrees(walls.map(::segment))
    val (x, y) = PlanFloorPose.rotate(to.x - from.x, to.y - from.y, -tilt)
    val side = PlanFloorPose.rotate(x, 0.0, tilt).let { PlanPixel(it.first, it.second) }
    val down = PlanFloorPose.rotate(0.0, y, tilt).let { PlanPixel(it.first, it.second) }
    val corners = listOf(from, from + side, to, from + down).map { pointAt(it) ?: return emptyList() }
    return corners.indices.map { PlanWall(corners[it], corners[(it + 1) % 4]) } + PlanWall(corners[0], corners[2]) + PlanWall(corners[1], corners[3])
}
