package br.com.medidor.app.domain

import kotlin.math.max

/**
 * Corners of an object recognized before its real distance is known. They are kept in the
 * environment at the best known distance, so they stay on the object while the camera moves, and
 * the small changes of shape between two images are smoothed.
 */
internal class PendingOutline(private val holdMillis: Long = 1500) {
    private companion object {
        /** Change of shape between two images of the same object, relative to its size. */
        const val SAME = .12
        const val SMOOTHING = .6
    }

    private var candidate: Int? = null
    private var seenAt = 0L

    /** World points that look like the corners from where the camera is; not a measurement. */
    var corners: List<Point3d> = emptyList()
        private set

    fun reset() {
        corners = emptyList()
        candidate = null
    }

    fun miss(nowMillis: Long) {
        if (nowMillis - seenAt > holdMillis) reset()
    }

    /** [rays] are the directions, with unit length, from the [eye] to the corners, about [distance] meters away. */
    fun observe(eye: Point3d, rays: List<Point3d>, distance: Double, nowMillis: Long) {
        miss(nowMillis)
        val before = corners.map { direction(eye, it) }
        val smoothed = if (before.isEmpty()) rays else smoothed(before, rays)
        if (smoothed == null && candidate != rays.size) {
            // One odd contour, such as a drawing inside the object, must not move the lines.
            candidate = rays.size
            return
        }
        candidate = null
        seenAt = nowMillis
        corners = (smoothed ?: rays).map { Point3d(eye.x + it.x * distance, eye.y + it.y * distance, eye.z + it.z * distance) }
    }

    /** The new place with a steadier shape; null when it is not the same outline. */
    private fun smoothed(before: List<Point3d>, rays: List<Point3d>): List<Point3d>? {
        if (before.size != rays.size) return null
        // The distance is not known, so the whole outline may have shifted; only its shape is compared.
        val shift = minus(middle(rays), middle(before))
        val expected = before.map { plus(it, shift, 1.0) }
        val aligned = CornerAlignment.align(rays, expected, closed = true)
        val size = expected.maxOf { a -> expected.maxOf { b -> MeshGeometry.distance(a, b) } }
        if (aligned.indices.any { MeshGeometry.distance(aligned[it], expected[it]) > max(.01, size * SAME) }) return null
        return aligned.indices.map { plus(aligned[it], minus(expected[it], aligned[it]), SMOOTHING) }
    }

    private fun direction(eye: Point3d, point: Point3d): Point3d {
        val size = MeshGeometry.distance(eye, point)
        return Point3d((point.x - eye.x) / size, (point.y - eye.y) / size, (point.z - eye.z) / size)
    }

    private fun middle(points: List<Point3d>) =
        Point3d(points.sumOf { it.x } / points.size, points.sumOf { it.y } / points.size, points.sumOf { it.z } / points.size)

    private fun minus(a: Point3d, b: Point3d) = Point3d(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun plus(a: Point3d, b: Point3d, part: Double) = Point3d(a.x + b.x * part, a.y + b.y * part, a.z + b.z * part)
}
