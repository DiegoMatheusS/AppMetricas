package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.acos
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
    private const val MIN_INLIERS = .6

    data class Result(val plane: SurfacePlane, val raised: Boolean)

    /** [support] is the plane tracked by ARCore under the object; null when none was recognized. */
    fun find(samples: List<Point3d>, eye: Point3d, support: SurfacePlane?): Result? {
        val valid = samples.filter { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
        if (support != null) {
            val raised = valid.count { sample ->
                val hit = support.intersect(eye, Point3d(sample.x - eye.x, sample.y - eye.y, sample.z - eye.z))
                hit != null && ArMeasurementChecks.raisedAbovePlane(
                    MeshGeometry.distance(eye, sample).toFloat(), MeshGeometry.distance(eye, hit).toFloat())
            }
            if (valid.size < MIN_SAMPLES || raised * 2 < valid.size) return Result(support, false)
        }
        if (valid.size < MIN_SAMPLES) return null
        val tolerance = maxOf(.008, valid.sumOf { MeshGeometry.distance(it, eye) } / valid.size * .015)
        // The top of a box is parallel to the table: keep the well tracked direction, fit only the height.
        if (support != null) {
            val middle = valid.map(support::height).sorted()[valid.size / 2]
            val inliers = valid.map(support::height).filter { abs(it - middle) <= tolerance }
            val planar = fit(valid, tolerance)
            val tilt = planar?.let { angle(it.normal, support.normal) } ?: 0.0
            if (inliers.size >= valid.size * MIN_INLIERS && tilt < Math.toRadians(15.0)) {
                val height = inliers.average()
                val n = support.normal
                return Result(SurfacePlane(Point3d(support.point.x + n.x * height, support.point.y + n.y * height,
                    support.point.z + n.z * height), n), true)
            }
            return planar?.let { Result(it, true) }
        }
        return fit(valid, tolerance)?.let { Result(it, true) }
    }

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
