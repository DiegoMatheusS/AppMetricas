package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Finds the surface under the crosshair. A tracked plane may be the floor seen through a plain
 * table, and the depth of a plain surface may be a guess, so both have to agree with points that
 * can be trusted. When they contradict each other there is no reading, instead of a wrong one.
 */
internal object AimSurface {
    private const val NEAREST = .12
    private const val FARTHEST = 8.0
    private const val MIN_POINTS = 5
    private const val MOST = 24
    private val NEAR = cos(Math.toRadians(3.0))
    private val WIDER = cos(Math.toRadians(6.0))
    private val REACH = cos(Math.toRadians(9.0))

    /** [support]: index of the tracked plane the point lies on, or null when only trusted points show the surface. */
    class Aimed(val position: Point3d, val surface: SurfacePlane, val support: Int?)

    /**
     * Where to look for the depth around the crosshair, as tangents of the angles from the center.
     * There are more looks near the center, where the point will be marked.
     */
    val looks: List<Pair<Double, Double>> = listOf(0.0 to 1, .8 to 6, 1.7 to 10, 2.7 to 12, 4.8 to 10, 7.5 to 12)
        .flatMap { (degrees, count) ->
            val radius = tan(Math.toRadians(degrees))
            List(count) { index -> (2 * PI * index / count).let { radius * cos(it) to radius * sin(it) } }
        }

    /**
     * [ray] goes from [eye] through the crosshair. [supports] are the planes tracked under it, best
     * first; [depth] is the distance estimated there, which may be a guess; [points] are trusted.
     * [reference] is the surface of a card or sheet of known size lying nearby.
     */
    fun locate(
        eye: Point3d, ray: Point3d, supports: List<SurfacePlane>, depth: Double?, points: List<Point3d>,
        reference: SurfacePlane? = null
    ): Aimed? {
        val near = near(eye, ray, points)
        if (reference != null) on(reference, eye, ray, points)?.let { return Aimed(it, reference, null) }
        if (near.size < MIN_POINTS) {
            // Nothing trusted to compare with: only a tracked plane that the estimated depth does not contradict.
            val support = supports.firstOrNull() ?: return null
            val position = reach(support, eye, ray) ?: return null
            val away = MeshGeometry.distance(position, eye)
            if (near.any { abs(support.height(it)) > tolerance(it, eye) }) return null
            if (depth != null && abs(depth / away - 1) > .1 && abs(depth - away) > .03) return null
            return Aimed(position, support, 0)
        }
        val around = points.filter { along(eye, ray, it) in REACH..WIDER }
        supports.forEachIndexed { index, support ->
            val found = MeasuredSurface.find(near, eye, support, around) ?: return@forEachIndexed
            if (!agree(found.plane, near, eye)) return@forEachIndexed
            val position = reach(found.plane, eye, ray) ?: return@forEachIndexed
            return Aimed(position, found.plane, if (found.raised) null else index)
        }
        val local = MeasuredSurface.find(near, eye, null)?.plane
            ?.let { SurfacePlane(it.point, MeasuredSurface.straightened(it.normal, supports.map(SurfacePlane::normal))) } ?: return null
        return reach(local, eye, ray)?.let { Aimed(it, local, null) }
    }

    /** Point under the crosshair on a [surface] already chosen, or null when it shows something else. */
    fun on(surface: SurfacePlane, eye: Point3d, ray: Point3d, points: List<Point3d>): Point3d? {
        val near = near(eye, ray, points)
        if (near.size >= MIN_POINTS && near.count { abs(surface.height(it)) > 2 * tolerance(it, eye) } * 2 > near.size) return null
        return reach(surface, eye, ray)
    }

    /** What is under the crosshair, of any shape, or null while the trusted [points] do not agree on its distance. */
    fun target(eye: Point3d, ray: Point3d, points: List<Point3d>): Point3d? {
        val distances = near(eye, ray, points).map { MeshGeometry.distance(it, eye) }.sorted()
        if (distances.size < MIN_POINTS) return null
        val middle = distances[distances.size / 2]
        if (middle !in NEAREST..FARTHEST || distances.count { abs(it - middle) <= max(.03, middle * .06) } * 2 <= distances.size) return null
        val along = middle / sqrt(ray.x * ray.x + ray.y * ray.y + ray.z * ray.z)
        return Point3d(eye.x + ray.x * along, eye.y + ray.y * along, eye.z + ray.z * along)
    }

    /** Trusted points next to the crosshair; a little farther from it when there are few of them. */
    private fun near(eye: Point3d, ray: Point3d, points: List<Point3d>): List<Point3d> {
        val close = points.filter { along(eye, ray, it) >= NEAR }
        val chosen = if (close.size > MIN_POINTS) close else points.filter { along(eye, ray, it) >= WIDER }
        return if (chosen.size <= MOST) chosen else List(MOST) { chosen[it * chosen.size / MOST] }
    }

    private fun agree(plane: SurfacePlane, points: List<Point3d>, eye: Point3d) =
        points.count { abs(plane.height(it)) <= tolerance(it, eye) } * 2 > points.size

    private fun tolerance(point: Point3d, eye: Point3d) = max(.01, MeshGeometry.distance(point, eye) * .025)

    private fun reach(surface: SurfacePlane, eye: Point3d, ray: Point3d) =
        surface.intersect(eye, ray)?.takeIf { MeshGeometry.distance(it, eye) in NEAREST..FARTHEST }

    /** Cosine of the angle between the crosshair and a point. */
    private fun along(eye: Point3d, ray: Point3d, point: Point3d): Double {
        val x = point.x - eye.x
        val y = point.y - eye.y
        val z = point.z - eye.z
        val size = sqrt((x * x + y * y + z * z) * (ray.x * ray.x + ray.y * ray.y + ray.z * ray.z))
        return if (size > 1e-9) (x * ray.x + y * ray.y + z * ray.z) / size else -1.0
    }
}
