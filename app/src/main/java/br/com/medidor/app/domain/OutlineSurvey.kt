package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max

/**
 * Places the outline seen by the camera on the surface of the object. A plane tracked by ARCore or
 * a depth reading is only believed when something independent agrees with it: the shift of the
 * outline while the camera moves, or trustworthy points on the object. A wrong distance would
 * multiply every measurement, so without agreement there is no measurement.
 */
internal class OutlineSurvey {
    private companion object {
        const val NEAREST = .12
        const val FARTHEST = 8.0
        const val MIN_AGREEING = 5
        /** Enough to measure from the movement of the camera alone. */
        const val GOOD_ERROR = .05
        /** A tracked plane this close to the object is the one it lies on. */
        const val CLOSE = .015
        val UP = Point3d(0.0, 1.0, 0.0)
    }

    /**
     * World directions from [eye] to the outline, plus what is known about the place:
     * [supports] are the planes tracked under its middle, best first; [inside] and [around] are
     * reliable points on the object and just outside it.
     */
    class Sighting(
        val eye: Point3d, val corners: List<Point3d>, val supports: List<SurfacePlane>,
        val inside: List<Point3d>, val around: List<Point3d>,
        /** Surface of a card or sheet of known size lying beside the object. */
        val reference: SurfacePlane? = null
    )

    /** [error]: relative uncertainty of the distance. [support]: index of the tracked plane the outline lies on. */
    class Placement(val corners: List<Point3d>, val plane: SurfacePlane, val support: Int?, val error: Double)

    private val parallax = OutlineParallax()

    /** Middle of the object, once its distance is known from the movement of the camera. */
    var center: Point3d? = null
        private set

    fun reset() {
        parallax.reset()
        center = null
    }

    /** Null while the distance is not confirmed: the camera has to move a little more. */
    fun observe(sighting: Sighting, nowMillis: Long): Placement? {
        parallax.observe(sighting.eye, sighting.corners, nowMillis)
        val candidates = candidates(sighting)
        // The tracked plane is steadier than the outline alone, so it wins whenever both agree.
        var moved = false
        for (candidate in candidates) {
            val fix = parallax.locate(candidate.plane.normal) ?: continue
            moved = true
            if (!matches(candidate.plane, fix, sighting.eye)) continue
            center = fix.center
            return placed(sighting, candidate.plane, candidate.support, if (candidate.support != null) .01 else .02)
        }
        val normal = direction(listOfNotNull(sighting.reference) + sighting.supports)
        val fix = normal?.let(parallax::locate)
        center = fix?.center
        if (fix != null) return if (fix.error > GOOD_ERROR) null
            else placed(sighting, SurfacePlane(fix.center, normal), null, fix.error)
        if (moved) return null
        // The camera has not moved enough, but a known size gives the distance from a single place.
        if (sighting.reference != null) return placed(sighting, sighting.reference, null, .015)
        // Points on the object may still confirm a tracked plane.
        return candidates.firstOrNull { it.tracked && agreeing(it.plane, sighting) >= MIN_AGREEING }
            ?.let { placed(sighting, it.plane, it.support, .02) }
    }

    private class Candidate(val plane: SurfacePlane, val support: Int?, val tracked: Boolean)

    private fun candidates(sighting: Sighting): List<Candidate> {
        val known = listOfNotNull(sighting.reference?.let { Candidate(it, null, true) })
        val found = known + sighting.supports.mapIndexedNotNull { index, support ->
            MeasuredSurface.find(sighting.inside, sighting.eye, support, sighting.around)
                ?.let { Candidate(it.plane, if (it.raised) null else index, true) }
        }
        return found.ifEmpty { listOfNotNull(MeasuredSurface.find(sighting.inside, sighting.eye, null)
            ?.let { Candidate(it.plane, null, false) }) }
    }

    /** Reliable points lying on the plane, when they are most of those that should. */
    private fun agreeing(plane: SurfacePlane, sighting: Sighting): Int {
        val points = sighting.inside + sighting.around
        val near = points.count { abs(plane.height(it)) <= max(.01, MeshGeometry.distance(it, sighting.eye) * .025) }
        return if (near * 2 >= points.size) near else 0
    }

    private fun matches(plane: SurfacePlane, fix: OutlineParallax.Fix, eye: Point3d): Boolean {
        val hit = plane.intersect(eye, minus(fix.center, eye)) ?: return false
        return abs(MeshGeometry.distance(hit, eye) / MeshGeometry.distance(fix.center, eye) - 1) <= max(CLOSE, fix.error * 2)
    }

    /**
     * Direction of the surface when no tracked plane is right. Almost everything lies flat or stands
     * upright, and knowing the direction makes the distance far more precise than the corners alone.
     */
    private fun direction(supports: List<SurfacePlane>): Point3d? {
        val corners = parallax.corners()
        val fitted = (if (corners.size >= 3) MeasuredSurface.through(corners) else null)?.normal
            ?: return supports.firstOrNull()?.normal ?: UP
        return MeasuredSurface.straightened(fitted, supports.map { it.normal })
    }

    private fun placed(sighting: Sighting, plane: SurfacePlane, support: Int?, error: Double): Placement? {
        val corners = sighting.corners.map { ray ->
            plane.intersect(sighting.eye, ray)?.takeIf { MeshGeometry.distance(it, sighting.eye) in NEAREST..FARTHEST } ?: return null
        }
        return Placement(corners, plane, support, error)
    }

    private fun minus(a: Point3d, b: Point3d) = Point3d(a.x - b.x, a.y - b.y, a.z - b.z)
}
