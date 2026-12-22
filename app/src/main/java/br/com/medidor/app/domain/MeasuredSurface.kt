package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.sqrt

/** A plane in world coordinates; [normal] has unit length. */
internal data class SurfacePlane(val point: Point3d, val normal: Point3d) {
    fun height(p: Point3d): Double =
        (p.x - point.x) * normal.x + (p.y - point.y) * normal.y + (p.z - point.z) * normal.z

    /** Where the camera ray meets the plane, or null when it is nearly parallel or behind the camera. */
    fun intersect(eye: Point3d, direction: Point3d): Point3d? {
        val size = sqrt(direction.x * direction.x + direction.y * direction.y + direction.z * direction.z)
        if (!size.isFinite() || size < 1e-9) return null
        val facing = (direction.x * normal.x + direction.y * normal.y + direction.z * normal.z) / size
        if (abs(facing) < .12) return null
        val along = -height(eye) / facing / size
        if (!along.isFinite() || along <= 0) return null
        return Point3d(eye.x + direction.x * along, eye.y + direction.y * along, eye.z + direction.z * along)
    }
}

/**
 * Finds the surface of the outlined object from depth samples taken well inside its contour.
 * Depth is least reliable exactly at the corners, so the corners are placed on this surface
 * instead of reading one depth value at each of them.
 */
internal object MeasuredSurface {
    private const val MIN_SAMPLES = 6
    private const val MIN_AROUND = 4
    private const val MIN_INLIERS = .6
    private val MIN_INCLINATION = Math.toRadians(15.0)
    private val STRAIGHT = Math.toRadians(18.0)

    data class Result(val plane: SurfacePlane, val raised: Boolean)

    /**
     * [samples] lie inside the outline and [around] just outside it, on the supporting surface.
     * [support] is the plane tracked by ARCore under the object; null when none was recognized.
     */
    fun find(samples: List<Point3d>, eye: Point3d, support: SurfacePlane?, around: List<Point3d> = emptyList()): Result? {
        val inside = samples.filter(::finite)
        if (support == null) return fit(inside, tolerance(inside, eye))?.let { Result(it, true) }
        if (inside.size < MIN_SAMPLES) return Result(support, false)
        val tolerance = tolerance(inside, eye)
        val offset = depthOffset(around, eye, support)
        val heights = inside.map(support::height)
        val middle = median(heights)
        if (!isRaised(inside, middle, eye, support, offset)) return Result(support, false)

        // The top of a box is parallel to the table: keep the well tracked direction, fit only the height.
        val level = heights.filter { abs(it - middle) <= tolerance }
        val inclined = fit(inside, tolerance)?.takeIf { plane ->
            angle(plane.normal, support.normal) > MIN_INCLINATION &&
                median(heights.map { abs(it - middle) }) > 1.5 * median(inside.map { abs(plane.height(it)) })
        }
        if (inclined != null) return Result(inclined, true)
        if (level.size < inside.size * MIN_INLIERS) return null
        val height = level.average() - (offset ?: 0.0)
        val n = support.normal
        return Result(SurfacePlane(Point3d(support.point.x + n.x * height, support.point.y + n.y * height,
            support.point.z + n.z * height), n), true)
    }

    /**
     * Depth is often a little too near or too far as a whole. The same shift appears on the table
     * right beside the object, so comparing both cancels it and reveals even thin objects.
     */
    private fun depthOffset(around: List<Point3d>, eye: Point3d, support: SurfacePlane): Double? {
        val heights = around.filter(::finite).filter {
            abs(support.height(it)) <= maxOf(.02, MeshGeometry.distance(it, eye) * .04)
        }.map(support::height)
        return if (heights.size >= MIN_AROUND) median(heights) else null
    }

    private fun isRaised(inside: List<Point3d>, middle: Double, eye: Point3d, support: SurfacePlane, offset: Double?): Boolean {
        if (offset != null) {
            val towardsCamera = if (support.height(eye) >= 0) 1 else -1
            return (middle - offset) * towardsCamera > maxOf(.008, averageDistance(inside, eye) * .012)
        }
        val raised = inside.count { sample ->
            val hit = support.intersect(eye, minus(sample, eye))
            hit != null && ArMeasurementChecks.raisedAbovePlane(
                MeshGeometry.distance(eye, sample).toFloat(), MeshGeometry.distance(eye, hit).toFloat())
        }
        return raised * 2 >= inside.size
    }

    private fun tolerance(points: List<Point3d>, eye: Point3d) = maxOf(.008, averageDistance(points, eye) * .015)

    private fun averageDistance(points: List<Point3d>, eye: Point3d) =
        if (points.isEmpty()) 0.0 else points.sumOf { MeshGeometry.distance(it, eye) } / points.size

    private fun median(values: List<Double>): Double {
        val ordered = values.sorted()
        val half = ordered.size / 2
        return if (ordered.size % 2 == 1) ordered[half] else (ordered[half - 1] + ordered[half]) / 2
    }

    private fun finite(p: Point3d) = p.x.isFinite() && p.y.isFinite() && p.z.isFinite()

    private fun angle(a: Point3d, b: Point3d) =
        acos(abs(a.x * b.x + a.y * b.y + a.z * b.z).coerceAtMost(1.0))

    /** Every triple proposes a plane; the best one is refined by least squares over its inliers. */
    private fun fit(points: List<Point3d>, tolerance: Double): SurfacePlane? {
        var best: SurfacePlane? = null
        var bestCount = 0
        for (i in points.indices) for (j in i + 1 until points.size) for (k in j + 1 until points.size) {
            val plane = through(points[i], points[j], points[k]) ?: continue
            val count = points.count { abs(plane.height(it)) <= tolerance }
            if (count > bestCount) { best = plane; bestCount = count }
        }
        val plane = best ?: return null
        if (bestCount < MIN_SAMPLES || bestCount < points.size * MIN_INLIERS) return null
        return refine(plane, points.filter { abs(plane.height(it)) <= tolerance })
    }

    /** Plane that best follows a few [corners], however uneven they are. */
    fun through(corners: List<Point3d>): SurfacePlane? {
        var widest: SurfacePlane? = null
        var size = 0.0
        for (i in corners.indices) for (j in i + 1 until corners.size) for (k in j + 1 until corners.size) {
            val normal = cross(minus(corners[j], corners[i]), minus(corners[k], corners[i]))
            val area = dot(normal, normal)
            if (area > size) through(corners[i], corners[j], corners[k])?.let { widest = it; size = area }
        }
        return widest?.let { refine(it, corners) }
    }

    /**
     * Almost every surface lies flat or stands upright, so a direction measured close to that, or to
     * one of the [known] directions, is taken as exactly that: a few points give it with little precision.
     */
    fun straightened(normal: Point3d, known: List<Point3d> = emptyList()): Point3d {
        val size = hypot(normal.x, normal.z)
        val upright = if (size > .5) Point3d(normal.x / size, 0.0, normal.z / size) else null
        val usual = known + Point3d(0.0, 1.0, 0.0) + listOfNotNull(upright)
        return usual.firstOrNull { angle(it, normal) <= STRAIGHT } ?: normal
    }

    private fun through(a: Point3d, b: Point3d, c: Point3d): SurfacePlane? {
        val normal = cross(minus(b, a), minus(c, a))
        val size = sqrt(dot(normal, normal))
        // Nearly aligned samples define no direction.
        val longest = maxOf(MeshGeometry.distance(a, b), MeshGeometry.distance(b, c), MeshGeometry.distance(a, c))
        if (size < 1e-8 || size < longest * longest * .15) return null
        return SurfacePlane(a, scale(normal, 1 / size))
    }

    private fun refine(plane: SurfacePlane, points: List<Point3d>): SurfacePlane {
        val n = plane.normal
        val seed = if (abs(n.x) < .8) Point3d(1.0, 0.0, 0.0) else Point3d(0.0, 1.0, 0.0)
        val u = cross(n, seed).let { scale(it, 1 / sqrt(dot(it, it))) }
        val v = cross(n, u)
        val center = Point3d(points.sumOf { it.x } / points.size, points.sumOf { it.y } / points.size,
            points.sumOf { it.z } / points.size)
        var uu = 0.0; var uv = 0.0; var vv = 0.0; var uh = 0.0; var vh = 0.0
        points.forEach {
            val d = minus(it, center)
            val a = dot(d, u); val b = dot(d, v); val h = dot(d, n)
            uu += a * a; uv += a * b; vv += b * b; uh += a * h; vh += b * h
        }
        val determinant = uu * vv - uv * uv
        if (determinant < 1e-14) return SurfacePlane(center, n)
        val slopeU = (uh * vv - vh * uv) / determinant
        val slopeV = (vh * uu - uh * uv) / determinant
        val tilted = minus(minus(n, scale(u, slopeU)), scale(v, slopeV))
        return SurfacePlane(center, scale(tilted, 1 / sqrt(dot(tilted, tilted))))
    }

    private fun minus(a: Point3d, b: Point3d) = Point3d(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun scale(a: Point3d, k: Double) = Point3d(a.x * k, a.y * k, a.z * k)
    private fun dot(a: Point3d, b: Point3d) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Point3d, b: Point3d) =
        Point3d(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
}
