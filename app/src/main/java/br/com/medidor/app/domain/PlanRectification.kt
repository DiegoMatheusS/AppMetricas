package br.com.medidor.app.domain

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class RectifiedSize(val width: Int, val height: Int)

/**
 * Users must select corners of a flat, rectangular sheet clockwise:
 * upper-left, upper-right, lower-right, lower-left.
 * Output aspect ratio comes from the sheet's KNOWN width / height.
 */
object PlanRectification {
    fun targetSize(
        corners: List<PlanPoint>,
        imageWidth: Int,
        imageHeight: Int,
        sheetWidthCm: Double,
        sheetHeightCm: Double
    ): RectifiedSize? {
        if (corners.size != 4 || imageWidth < 32 || imageHeight < 32 ||
            !sheetWidthCm.isFinite() || !sheetHeightCm.isFinite() ||
            sheetWidthCm <= 0 || sheetHeightCm <= 0) return null

        val aspect = sheetWidthCm / sheetHeightCm
        if (!aspect.isFinite() || aspect !in .2..5.0) return null

        // Convex, non-self-intersecting quadrilateral of meaningful size.
        fun cross(a: PlanPoint, b: PlanPoint, c: PlanPoint): Double =
            (b.x - a.x).toDouble() * (c.y - b.y) -
                (b.y - a.y).toDouble() * (c.x - b.x)
        val turns = (0..3).map { i ->
            cross(corners[i], corners[(i + 1) % 4], corners[(i + 2) % 4])
        }
        if (turns.any { !it.isFinite() || it < .0008 }) return null
        val area = kotlin.math.abs((0..3).sumOf { i ->
            val a = corners[i]
            val b = corners[(i + 1) % 4]
            a.x.toDouble() * b.y - b.x.toDouble() * a.y
        }) / 2
        if (area < .025) return null

        fun length(a: PlanPoint, b: PlanPoint) =
            hypot((a.x - b.x).toDouble() * imageWidth, (a.y - b.y).toDouble() * imageHeight)
        val rawWidth = max(length(corners[0], corners[1]), length(corners[3], corners[2]))
        val rawHeight = rawWidth / aspect
        val ratio = min(2048.0 / rawWidth, 2048.0 / rawHeight).coerceAtMost(1.0)
        val width = (rawWidth * ratio).roundToInt().coerceIn(64, 2048)
        val height = (width / aspect).roundToInt().coerceIn(64, 2048)
        return RectifiedSize(width, height)
    }
}

/**
 * All plans are centered around their image midpoint, then rotated in the
 * plan XY axes (screen Y increases downward), then translated by X/Y meters.
 */
object PlanFloorPose {
    fun rotate(x: Double, y: Double, degrees: Double): Pair<Double, Double> {
        require(x.isFinite() && y.isFinite() && degrees.isFinite())
        val a = Math.toRadians(degrees)
        val c = kotlin.math.cos(a)
        val s = kotlin.math.sin(a)
        return (x * c - y * s) to (x * s + y * c)
    }

    /** [floor] in the position it has as seen from [base], which stays where its own sheet is. */
    fun relativeTo(base: PlanFloor, floor: PlanFloor): PlanFloor {
        val (x, y) = rotate(floor.offsetXMeters - base.offsetXMeters, floor.offsetYMeters - base.offsetYMeters, -base.rotationDegrees)
        return floor.copy(offsetXMeters = x, offsetYMeters = y,
            rotationDegrees = normalizeDegrees(floor.rotationDegrees - base.rotationDegrees))
    }

    fun normalizeDegrees(degrees: Double): Double {
        require(degrees.isFinite())
        val result = (degrees + 180.0) % 360.0
        return (if (result < 0) result + 360 else result) - 180.0
    }

    fun localMeters(floor: PlanFloor, point: PlanPoint): Pair<Double, Double>? {
        val world = FloorPlanMath.worldPointMeters(floor, point) ?: return null
        val center = FloorPlanMath.worldPointMeters(floor, PlanPoint(.5f, .5f)) ?: return null
        return (world.first - center.first) to (world.second - center.second)
    }

    /** Where a point of [floor] is in the project, with y going down as in its image. */
    fun worldMeters(floor: PlanFloor, point: PlanPoint): Pair<Double, Double>? {
        val (x, y) = localMeters(floor, point) ?: return null
        val (across, down) = rotate(x, y, floor.rotationDegrees)
        return across + floor.offsetXMeters to down + floor.offsetYMeters
    }

    /** The walls and stairs of [other] in pixels of the image of [floor], where they are under or over it. Some can be outside. */
    internal fun seenFrom(floor: PlanFloor, other: PlanFloor): List<PixelSegment> {
        val pixelsPerMeter = FloorPlanMath.pixelsPerMeter(floor) ?: return emptyList()
        fun seen(point: PlanPoint): PlanPixel? {
            val (x, y) = worldMeters(other, point) ?: return null
            val (across, down) = rotate(x - floor.offsetXMeters, y - floor.offsetYMeters, -floor.rotationDegrees)
            return PlanPixel(floor.imageWidth / 2.0 + across * pixelsPerMeter, floor.imageHeight / 2.0 + down * pixelsPerMeter)
        }
        return (other.walls + other.stairLines()).mapNotNull { PixelSegment(seen(it.start) ?: return@mapNotNull null, seen(it.end) ?: return@mapNotNull null) }
    }

    /** [floor] after the plan under it was dragged by [across] and [down] pixels of the image of [floor]. */
    fun slid(floor: PlanFloor, across: Double, down: Double): PlanFloor {
        val pixelsPerMeter = FloorPlanMath.pixelsPerMeter(floor) ?: return floor
        val (x, y) = rotate(across / pixelsPerMeter, down / pixelsPerMeter, floor.rotationDegrees)
        return floor.copy(offsetXMeters = floor.offsetXMeters - x, offsetYMeters = floor.offsetYMeters - y)
    }
}
