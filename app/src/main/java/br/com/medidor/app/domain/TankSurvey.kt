package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Dimensions of a cylindrical or spherical tank seen by the camera.
 *
 * The visible edges of a round tank are not the ends of its diameter: the camera sees slightly
 * less than half of it, so the distance between both edges is always too short. The diameter is
 * calculated from the angle between the edges and the distance to the front of the tank. Depth is
 * read only on that front, where it is reliable, and never at the edges.
 */
internal object TankSurvey {
    /** Depth points needed on the front of the tank. */
    const val MIN_SAMPLES = 4
    private const val MAX_SLOPE = 7.0
    private val DIMENSION_RANGE = .02..30.0

    /** Upright tank: [edges] are the rays to both sides and [front] the surface along its middle. */
    fun uprightDiameter(eye: Point3d, edges: Pair<Point3d, Point3d>, front: List<Point3d>): List<Point3d>? =
        diameter(eye, edges, front, Point3d(0.0, 1.0, 0.0))

    /** Lying tank: the direction of its axis comes from the same samples along the front. */
    fun lyingDiameter(eye: Point3d, edges: Pair<Point3d, Point3d>, front: List<Point3d>): List<Point3d>? {
        val axis = levelLine(front)?.second ?: return null
        return diameter(eye, edges, front, axis)
    }

    /** Spherical tank: [front] must be close to the center of the outline. */
    fun sphereDiameter(eye: Point3d, edges: Pair<Point3d, Point3d>, front: List<Point3d>): List<Point3d>? =
        diameter(eye, edges, front, null)

    /**
     * Height along the front of an upright tank, from the rays to its top and bottom.
     * [diameter] tells how far the back is: seen from above, the outline ends at the back rim.
     */
    fun height(eye: Point3d, ends: Pair<Point3d, Point3d>, front: List<Point3d>, diameter: Double): List<Point3d>? {
        val valid = front.filter(::finite)
        distanceToFront(valid.map { minus(it, eye).copy(y = 0.0) }) ?: return null
        val point = Point3d(median(valid.map { it.x }), eye.y, median(valid.map { it.z }))
        return along(eye, ends, point, Point3d(0.0, 1.0, 0.0), diameter)
    }

    /** Length along the front of a lying tank, from the rays to both of its ends. */
    fun length(eye: Point3d, ends: Pair<Point3d, Point3d>, front: List<Point3d>, diameter: Double): List<Point3d>? {
        val (point, direction) = levelLine(front) ?: return null
        distanceToFront(front.filter(::finite).map { perpendicular(minus(it, eye), direction) }) ?: return null
        return along(eye, ends, point, direction, diameter)
    }

    /** Where the ray meets the plane that holds the line [from]–[to] and faces the camera. */
    fun drag(eye: Point3d, ray: Point3d, from: Point3d, to: Point3d): Point3d? {
        val line = unit(minus(to, from)) ?: return null
        val normal = unit(perpendicular(minus(from, eye), line)) ?: return null
        return SurfacePlane(from, normal).intersect(eye, ray)
            ?.takeIf { MeshGeometry.distance(it, from) in DIMENSION_RANGE }
    }

    private fun diameter(eye: Point3d, edges: Pair<Point3d, Point3d>, front: List<Point3d>, axis: Point3d?): List<Point3d>? {
        // Seen along the axis, the edges are tangents to a circle.
        fun flat(v: Point3d) = if (axis == null) v else perpendicular(v, axis)
        val first = unit(flat(edges.first)) ?: return null
        val second = unit(flat(edges.second)) ?: return null
        val valid = front.filter(::finite)
        val toFront = distanceToFront(valid.map { flat(minus(it, eye)) }) ?: return null
        val half = acos(dot(first, second).coerceIn(-1.0, 1.0)) / 2
        if (half !in Math.toRadians(.5)..Math.toRadians(70.0)) return null
        val radius = toFront * sin(half) / (1 - sin(half))
        if (radius * 2 !in DIMENSION_RANGE) return null
        // On the edge rays, at the distance of the center, both points are exactly one diameter apart.
        val level = axis?.let { times(it, median(valid.map { sample -> dot(minus(sample, eye), it) })) } ?: Point3d(0.0, 0.0, 0.0)
        return listOf(first, second).map { plus(plus(eye, level), times(it, toFront + radius)) }
    }

    /** The front of a tank is one straight line; readings that disagree belong to something else. */
    private fun distanceToFront(offsets: List<Point3d>): Double? {
        if (offsets.size < MIN_SAMPLES) return null
        val distances = offsets.map { sqrt(dot(it, it)) }
        val middle = median(distances)
        return middle.takeIf { median(distances.map { abs(it - middle) }) <= maxOf(.02, middle * .04) }
    }

    /** Ends of the line on the front of the tank, from the rays towards the ends of its outline. */
    private fun along(
        eye: Point3d, ends: Pair<Point3d, Point3d>, point: Point3d, direction: Point3d, diameter: Double
    ): List<Point3d>? {
        val offset = perpendicular(minus(point, eye), direction)
        val toFront = sqrt(dot(offset, offset))
        if (!toFront.isFinite() || toFront < 1e-6 || !diameter.isFinite() || diameter < 0) return null
        val facing = times(offset, 1 / toFront)
        /** How far the ray advances along the tank for each meter towards it. */
        fun slope(ray: Point3d) = (dot(ray, direction) / dot(ray, facing)).takeIf { dot(ray, facing) > 1e-9 && abs(it) < MAX_SLOPE }
        val slopes = listOf(slope(ends.first) ?: return null, slope(ends.second) ?: return null)
        val upper = slopes.max()
        val lower = slopes.min()
        // An end that the camera has already passed shows its cap, and the outline ends at the back.
        val high = upper * (if (upper < 0) toFront + diameter else toFront)
        val low = lower * (if (lower > 0) toFront + diameter else toFront)
        if (high - low !in DIMENSION_RANGE) return null
        val base = plus(eye, offset)
        return listOf(plus(base, times(direction, low)), plus(base, times(direction, high)))
    }

    /** Horizontal line through the samples; wrong readings are outvoted by the median slope. */
    private fun levelLine(samples: List<Point3d>): Pair<Point3d, Point3d>? {
        val valid = samples.filter(::finite)
        if (valid.size < MIN_SAMPLES) return null
        val alongX = valid.maxOf { it.x } - valid.minOf { it.x } >= valid.maxOf { it.z } - valid.minOf { it.z }
        fun main(p: Point3d) = if (alongX) p.x else p.z
        fun other(p: Point3d) = if (alongX) p.z else p.x
        val slopes = ArrayList<Double>()
        for (i in valid.indices) for (j in i + 1 until valid.size) {
            val step = main(valid[j]) - main(valid[i])
            if (abs(step) > 1e-3) slopes += (other(valid[j]) - other(valid[i])) / step
        }
        if (slopes.isEmpty()) return null
        val slope = median(slopes)
        val at = median(valid.map(::main))
        val offset = median(valid.map { other(it) - slope * main(it) }) + slope * at
        val size = hypot(1.0, slope)
        val y = median(valid.map { it.y })
        return if (alongX) Point3d(at, y, offset) to Point3d(1 / size, 0.0, slope / size)
            else Point3d(offset, y, at) to Point3d(slope / size, 0.0, 1 / size)
    }

    private fun median(values: List<Double>): Double {
        val ordered = values.sorted()
        val half = ordered.size / 2
        return if (ordered.size % 2 == 1) ordered[half] else (ordered[half - 1] + ordered[half]) / 2
    }

    private fun finite(p: Point3d) = p.x.isFinite() && p.y.isFinite() && p.z.isFinite()
    private fun unit(v: Point3d): Point3d? {
        val size = sqrt(dot(v, v))
        return if (size.isFinite() && size > 1e-9) times(v, 1 / size) else null
    }
    private fun perpendicular(v: Point3d, axis: Point3d) = minus(v, times(axis, dot(v, axis)))
    private fun plus(a: Point3d, b: Point3d) = Point3d(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun minus(a: Point3d, b: Point3d) = Point3d(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun times(a: Point3d, k: Double) = Point3d(a.x * k, a.y * k, a.z * k)
    private fun dot(a: Point3d, b: Point3d) = a.x * b.x + a.y * b.y + a.z * b.z
}
