package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Distance of a card or sheet of standardized size from a single image: the smaller it looks, the
 * farther it is. It needs neither a depth sensor nor movement of the camera.
 */
internal object KnownSheet {
    private const val WORST_SHAPE = .045
    private const val WORST_ERROR = .04
    /** The size of the image that the camera reports is not exact, and neither is the card. */
    private const val LENS_ERROR = .01
    /** Usual error of an edge direction, in radians. */
    private const val EDGE_NOISE = .0012

    /** [plane] is the surface the sheet lies on and [error] the relative uncertainty of its distance. */
    class Fix(val plane: SurfacePlane, val corners: List<Point3d>, val error: Double) {
        val center get() = plane.point
    }

    /**
     * [corners] are world directions from [eye] to an outline with four corners, in order. Null when
     * it does not have the shape of the [sheet]. [known] are directions of surfaces already tracked.
     */
    fun locate(eye: Point3d, corners: List<Point3d>, sheet: ReferenceSheet, known: List<Point3d> = emptyList()): Fix? {
        if (corners.size != 4) return null
        val rays = corners.map { unit(it) ?: return null }
        val seen = facing(rays) ?: return null
        val upright = hypot(seen.x, seen.z).takeIf { it > .5 }?.let { Point3d(seen.x / it, 0.0, seen.z / it) }
        // The direction read from such a small outline is imprecise, so the usual ones come first.
        val normals = known + Point3d(0.0, 1.0, 0.0) + listOfNotNull(upright, seen)
        return normals.firstNotNullOfOrNull { placed(eye, rays, it, sheet) }
    }

    private fun placed(eye: Point3d, rays: List<Point3d>, normal: Point3d, sheet: ReferenceSheet): Fix? {
        val heights = rays.map { dot(it, normal) }
        if (heights.any { abs(it) < .12 || it * heights[0] < 0 }) return null
        // The outline on a surface one meter away; the real one has the same shape and another size.
        val flat = rays.mapIndexed { index, ray -> scale(ray, 1 / abs(heights[index])) }
        fun side(index: Int) = MeshGeometry.distance(flat[index], flat[(index + 1) % 4])
        if (!alike(side(0), side(2)) || !alike(side(1), side(3))) return null
        if (!alike(MeshGeometry.distance(flat[0], flat[2]), MeshGeometry.distance(flat[1], flat[3]))) return null
        val a = (side(0) + side(2)) / 2
        val b = (side(1) + side(3)) / 2
        if (!alike(max(a, b) / min(a, b), sheet.longMm / sheet.shortMm)) return null
        val size = (sheet.longMm + sheet.shortMm) / 1000 / (a + b)
        val placed = flat.map { Point3d(eye.x + it.x * size, eye.y + it.y * size, eye.z + it.z * size) }
        val center = Point3d(placed.sumOf { it.x } / 4, placed.sumOf { it.y } / 4, placed.sumOf { it.z } / 4)
        val width = sheet.shortMm / 1000 / MeshGeometry.distance(center, eye)
        val error = hypot(LENS_ERROR, EDGE_NOISE / width)
        return if (error <= WORST_ERROR) Fix(SurfacePlane(center, normal), placed, error) else null
    }

    /** Direction of the surface where the outline is a parallelogram: opposite sides have the same length. */
    private fun facing(rays: List<Point3d>): Point3d? {
        val (a, b, c, d) = rays
        val whole = dot(cross(a, b), c)
        if (abs(whole) < 1e-9) return null
        val first = dot(cross(d, b), c) / whole
        val second = -dot(cross(a, d), c) / whole
        val third = dot(cross(a, b), d) / whole
        if (first <= 0 || second <= 0 || third <= 0) return null
        val corner = scale(a, first)
        return unit(cross(minus(scale(b, second), corner), minus(d, corner)))
    }

    private fun alike(a: Double, b: Double) = a > 0 && b > 0 && abs(a / b - 1) <= WORST_SHAPE

    private fun unit(p: Point3d): Point3d? = sqrt(dot(p, p)).takeIf { it.isFinite() && it > 1e-12 }?.let { scale(p, 1 / it) }
    private fun minus(a: Point3d, b: Point3d) = Point3d(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun scale(a: Point3d, k: Double) = Point3d(a.x * k, a.y * k, a.z * k)
    private fun dot(a: Point3d, b: Point3d) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Point3d, b: Point3d) =
        Point3d(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
}

/**
 * Remembers where the card lies while the camera moves, also when it leaves the image for a moment.
 * Used only from the renderer thread.
 */
internal class SheetReference {
    private companion object {
        const val MIN_LOOKS = 2
        const val MAX_LOOKS = 9
        const val KEEP_MILLIS = 10_000L
        /** The object has to lie next to the card, on the same surface. */
        const val REACH = .8
    }

    private val looks = mutableListOf<KnownSheet.Fix>()
    private var others = 0
    private var seenAt = 0L

    fun reset() {
        looks.clear()
        others = 0
    }

    /** The card as seen last, or null while it was not found or was lost. */
    fun corners(nowMillis: Long): List<Point3d>? = if (known(nowMillis)) looks.last().corners else null

    fun observe(fix: KnownSheet.Fix, nowMillis: Long) {
        if (nowMillis - seenAt > KEEP_MILLIS) reset()
        val last = looks.lastOrNull()
        if (last != null && MeshGeometry.distance(last.center, fix.center) > .02 + fix.error * 2) {
            // One odd outline is ignored; a card that was moved starts over.
            if (++others < 3) return
            looks.clear()
        }
        others = 0
        seenAt = nowMillis
        looks += fix
        if (looks.size > MAX_LOOKS) looks.removeAt(0)
    }

    /** Surface of the card for an object seen from [eye] in the direction of [ray], when it is beside the card. */
    fun surface(eye: Point3d, ray: Point3d, nowMillis: Long): SurfacePlane? {
        if (!known(nowMillis)) return null
        val center = Point3d(middle { it.center.x }, middle { it.center.y }, middle { it.center.z })
        val plane = SurfacePlane(center, looks.last().plane.normal)
        return plane.takeIf { surface -> surface.intersect(eye, ray)?.let { MeshGeometry.distance(it, center) <= REACH } == true }
    }

    private fun known(nowMillis: Long) = looks.size >= MIN_LOOKS && nowMillis - seenAt <= KEEP_MILLIS

    private fun middle(axis: (KnownSheet.Fix) -> Double): Double {
        val ordered = looks.map(axis).sorted()
        val half = ordered.size / 2
        return if (ordered.size % 2 == 1) ordered[half] else (ordered[half - 1] + ordered[half]) / 2
    }
}
