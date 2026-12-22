package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Finds how far an outlined object is from the way it shifts in the image while the camera moves,
 * using only the camera positions. Phones without a depth sensor guess the distance of a plain
 * white surface, sometimes several times too far; this needs nothing but the edges of the object.
 * Used only from the renderer thread.
 */
internal class OutlineParallax {
    private companion object {
        const val MAX_LOOKS = 24
        const val MIN_LOOKS = 4
        const val KEEP_MILLIS = 12_000L
        const val GAP_MILLIS = 2_000L
        const val NEAREST = .12
        const val FARTHEST = 12.0
        /** Usual error of an edge direction, in radians, and of the camera position, in meters. */
        const val EDGE_NOISE = .001
        const val POSITION_NOISE = .0015
        /** Beyond this relative error the distance says nothing useful yet. */
        const val WORST_ERROR = .12
    }

    /** Middle of the object and the relative uncertainty of its distance. */
    class Fix(val center: Point3d, val error: Double)

    private class Look(val eye: Point3d, val corners: List<Point3d>, val at: Long) {
        val center = checkNotNull(unit(corners.reduce(::plus)))
        val radius = corners.maxOf { angle(it, center) }
    }

    private val looks = mutableListOf<Look>()
    private var strange = 0
    private var latestAt = 0L

    fun reset() {
        looks.clear()
        strange = 0
        latestAt = 0L
    }

    /** World directions from the camera at [eye] to the corners of the outline, in order. */
    fun observe(eye: Point3d, corners: List<Point3d>, nowMillis: Long) {
        val rays = corners.map { unit(it) ?: return }
        if (rays.size < 3 || unit(rays.reduce(::plus)) == null) return
        if (nowMillis - latestAt > GAP_MILLIS) reset()
        looks.removeAll { nowMillis - it.at > KEEP_MILLIS }
        val last = looks.lastOrNull()
        val look = Look(eye, if (last?.corners?.size == rays.size) CornerAlignment.align(rays, last.corners, closed = true)
            else rays, nowMillis)
        if (last != null && !sameObject(look, last)) {
            // One odd contour is ignored; another object starts over.
            if (++strange < 3) return
            reset()
        }
        strange = 0
        latestAt = nowMillis
        // Standing still repeats the same view: keep only its newest reading.
        val near = looks.indexOfLast { MeshGeometry.distance(it.eye, eye) < .003 }
        if (near >= 0 && looks.size >= MIN_LOOKS) looks.removeAt(near)
        looks += look
        if (looks.size > MAX_LOOKS) looks.removeAt(0)
    }

    private fun sameObject(look: Look, last: Look): Boolean {
        if (look.radius / last.radius !in .6..1.67) return false
        val shift = MeshGeometry.distance(look.eye, last.eye) / NEAREST
        return angle(look.center, last.center) <= max(.03, last.radius * .25) + shift
    }

    /**
     * Where the object is, supposing that it lies on a surface with this [normal]; null until the
     * camera has moved enough. The middle of an outline seen at an angle is not the middle of the
     * object, so each outline is first straightened onto the surface.
     */
    fun locate(normal: Point3d): Fix? {
        val rays = looks.mapNotNull { look -> middle(look.corners, normal)?.let { look.eye to it } }
        if (rays.size < MIN_LOOKS) return null
        val meeting = meetMost(rays) ?: return null
        // The object moved, or the outline is not the same from every side.
        if (meeting.miss > max(.006, looks.last().radius * .04) || meeting.error > WORST_ERROR) return null
        return Fix(meeting.point, meeting.error)
    }

    /** Corners seen from enough places; the outline of a round object has none that stay put. */
    fun corners(): List<Point3d> {
        val count = looks.lastOrNull()?.corners?.size ?: return emptyList()
        val steady = looks.filter { it.corners.size == count }
        if (steady.size < MIN_LOOKS || steady.size * 2 < looks.size) return emptyList()
        return List(count) { index ->
            val corner = meetMost(steady.map { it.eye to it.corners[index] }) ?: return emptyList()
            if (corner.miss > max(.008, looks.last().radius * .05)) return emptyList()
            corner.point
        }
    }

    /** Direction to the middle of the area enclosed by the [corners] once they are laid on the surface. */
    private fun middle(corners: List<Point3d>, normal: Point3d): Point3d? {
        val side = if (dot(corners[0], normal) >= 0) 1.0 else -1.0
        val laid = corners.map { ray ->
            val facing = dot(ray, normal) * side
            if (facing < .1) return null
            times(ray, 1 / facing)
        }
        val origin = laid[0]
        var area = 0.0
        var sum = Point3d(0.0, 0.0, 0.0)
        for (index in 1 until laid.size - 1) {
            val a = minus(laid[index], origin)
            val b = minus(laid[index + 1], origin)
            val twice = dot(cross(a, b), normal)
            area += twice
            sum = plus(sum, times(plus(a, b), twice / 3))
        }
        return if (abs(area) < 1e-9) null else unit(plus(origin, times(sum, 1 / area)))
    }

    private class Meeting(val point: Point3d, val miss: Double, val error: Double)

    /** Wrong contours pull the meeting point: the worst is dropped while it clearly disagrees, up to a third. */
    private fun meetMost(rays: List<Pair<Point3d, Point3d>>): Meeting? {
        var kept = rays
        while (true) {
            val meeting = meet(kept) ?: return null
            if (kept.size <= MIN_LOOKS || kept.size * 3 <= rays.size * 2) return meeting
            val misses = kept.map { (eye, ray) -> miss(meeting.point, eye, ray) }
            val worst = misses.indices.maxBy { misses[it] }
            if (misses[worst] <= .004 || misses[worst] <= 2.5 * misses.sorted()[misses.size / 2]) return meeting
            kept = kept.filterIndexed { index, _ -> index != worst }
        }
    }

    /** Point closest to all the rays, and how well they fix its distance. */
    private fun meet(rays: List<Pair<Point3d, Point3d>>): Meeting? {
        var xx = 0.0; var xy = 0.0; var xz = 0.0; var yy = 0.0; var yz = 0.0; var zz = 0.0
        var bx = 0.0; var by = 0.0; var bz = 0.0
        for ((eye, d) in rays) {
            val a = 1 - d.x * d.x; val b = -d.x * d.y; val c = -d.x * d.z
            val e = 1 - d.y * d.y; val f = -d.y * d.z; val g = 1 - d.z * d.z
            xx += a; xy += b; xz += c; yy += e; yz += f; zz += g
            bx += a * eye.x + b * eye.y + c * eye.z
            by += b * eye.x + e * eye.y + f * eye.z
            bz += c * eye.x + f * eye.y + g * eye.z
        }
        val a = yy * zz - yz * yz; val b = xz * yz - xy * zz; val c = xy * yz - xz * yy
        val determinant = xx * a + xy * b + xz * c
        if (!determinant.isFinite() || determinant < 1e-9) return null
        val d = xx * zz - xz * xz; val e = xy * xz - xx * yz; val f = xx * yy - xy * xy
        val point = Point3d((a * bx + b * by + c * bz) / determinant, (b * bx + d * by + e * bz) / determinant,
            (c * bx + e * by + f * bz) / determinant)
        val eye = rays.last().first
        val away = MeshGeometry.distance(point, eye)
        if (away !in NEAREST..FARTHEST || rays.any { (from, ray) -> dot(minus(point, from), ray) <= 0 }) return null
        val miss = sqrt(rays.sumOf { (from, ray) -> miss(point, from, ray).let { it * it } } / rays.size)
        // How much the rays cross: parallel rays leave the distance open.
        val along = unit(minus(point, eye)) ?: return null
        val spread = rays.sumOf { (_, ray) -> 1 - dot(ray, along).let { it * it } }.coerceAtLeast(1e-12)
        // Errors of neighbouring frames are alike, so more frames help only up to a point.
        val repeated = sqrt(max(1.0, rays.size / 6.0))
        return Meeting(point, miss, hypot(max(miss, EDGE_NOISE), POSITION_NOISE / away) / sqrt(spread) * repeated)
    }

    private fun miss(point: Point3d, eye: Point3d, ray: Point3d) = unit(minus(point, eye))?.let { angle(it, ray) } ?: 1.0
}

private fun plus(a: Point3d, b: Point3d) = Point3d(a.x + b.x, a.y + b.y, a.z + b.z)
private fun minus(a: Point3d, b: Point3d) = Point3d(a.x - b.x, a.y - b.y, a.z - b.z)
private fun times(a: Point3d, k: Double) = Point3d(a.x * k, a.y * k, a.z * k)
private fun dot(a: Point3d, b: Point3d) = a.x * b.x + a.y * b.y + a.z * b.z
private fun cross(a: Point3d, b: Point3d) = Point3d(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
private fun angle(a: Point3d, b: Point3d) = acos(dot(a, b).coerceIn(-1.0, 1.0))
private fun unit(a: Point3d): Point3d? {
    val size = sqrt(dot(a, a))
    return if (size.isFinite() && size > 1e-9) times(a, 1 / size) else null
}
