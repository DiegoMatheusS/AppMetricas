package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * One edge seen from one place: the camera at [eye] and the world directions, with unit length, of
 * both ends. [noise] is the usual error of these directions, in radians.
 */
internal class EdgeSight(
    val eye: Point3d, val a: Point3d, val b: Point3d, val noise: Double,
    /** The end is outside the image, so the edge may go on. */
    val openA: Boolean = false, val openB: Boolean = false,
    /** The end is where this edge meets another one. */
    val cornerA: Boolean = false, val cornerB: Boolean = false,
    /** The other edge ends there too, so it is a point of the object and not only a place where one hides the other. */
    val tipA: Boolean = false, val tipB: Boolean = false,
    /** Brightness beside the edge. */
    val left: Double = 0.0, val right: Double = 0.0,
    val look: EdgeLook? = null
) {
    /** Plane through the camera and the edge. Every point of the edge lies on it. */
    val normal = unit(cross(a, b)) ?: Point3d(0.0, 0.0, 0.0)
    val width = angle(a, b)
    val valid = width > 1e-3 && width < 2.6

    fun reversed() = EdgeSight(eye, b, a, noise, openB, openA, cornerB, cornerA, tipB, tipA, right, left, look?.reversed())

    /** Place of a direction along the edge: 0 at the first end and 1 at the other one. */
    fun along(ray: Point3d): Double {
        val across = cross(normal, a)
        return atan2(dot(ray, across), dot(ray, a)) / width
    }
}

/**
 * An image together with the place it was taken from. [ray] gives the world direction, with unit
 * length, of a pixel, and [pixel] the place of a world point, or null when it is behind the camera.
 */
internal class EdgeView(
    val eye: Point3d, val width: Int, val height: Int,
    private val ray: (x: Double, y: Double) -> Point3d?, private val pixel: (Point3d) -> Pair<Double, Double>?,
    private val luma: (x: Int, y: Int) -> Int
) {
    private companion object {
        /**
         * Usual error, in pixels, of an edge fitted to the image and of one that the model only
         * pointed at. Most of it comes from the pose of the camera, not from the image.
         */
        const val SHARP = 1.2
        const val BLURRED = 2.0
    }

    /** Radians per pixel near the middle of the image. */
    private val step = angle(checkNotNull(ray(width / 2.0 - 50, height / 2.0)), checkNotNull(ray(width / 2.0 + 50, height / 2.0))) / 100

    fun sights(proposals: List<ImageEdge>): List<EdgeSight> =
        ImageEdges.find(proposals, width, height, luma).mapNotNull(::sight)

    /** Looks for an edge exactly where it should be in this image. */
    fun follow(expected: ImageEdge, reach: Double): EdgeSight? =
        ImageEdges.follow(expected, width, height, (reach / step).coerceIn(1.5, 6.0), luma)?.let(::sight)

    /** Where the edge from [a] to [b], in the world, would be in the image, or null when it is behind the camera. */
    fun edge(a: Point3d, b: Point3d): ImageEdge? {
        val (ax, ay) = pixel(a) ?: return null
        val (bx, by) = pixel(b) ?: return null
        return ImageEdge(ax, ay, bx, by, 1.0).takeIf { it.length.isFinite() && it.length >= 1 }
    }

    /** How far from the [expected] place something with this [look] is, up to [reach] radians away. */
    fun find(look: EdgeLook, expected: ImageEdge, reach: Double): EdgeLook.Shift? = look.find(expected, width, height, reach / step, luma)

    /** The longest part of the [line], from 0 to 1, where the image looks like that. */
    fun visible(look: EdgeLook, line: ImageEdge) = look.visible(line, width, height, luma)

    /** Where a point of the world is in the image, or null when it is outside. */
    fun place(point: Point3d): Pair<Double, Double>? =
        pixel(point)?.takeIf { (x, y) -> x in 0.0..width.toDouble() && y in 0.0..height.toDouble() }

    /** World direction, with unit length, of a pixel. */
    fun toward(x: Double, y: Double): Point3d? = ray(x, y)

    private fun sight(edge: ImageEdge): EdgeSight? {
        val a = ray(edge.ax, edge.ay) ?: return null
        val b = ray(edge.bx, edge.by) ?: return null
        return EdgeSight(eye, a, b, (if (edge.sharp) SHARP else BLURRED) * step,
            edge.openA, edge.openB, edge.cornerA, edge.cornerB, edge.tipA, edge.tipB, edge.left, edge.right,
            EdgeLook.of(edge, width, height, luma)).takeIf { it.valid }
    }
}

/**
 * Finds where a straight edge is from the way it shifts in the image while the camera moves. Each
 * view only tells the plane that contains the camera and the edge; planes from different places
 * cross on the edge itself. Only the positions of the camera give the size.
 */
internal object EdgeParallax {
    private const val POSITION_NOISE = .0012
    private const val MIN_SIGHTS = 4
    /** The place of a corner along an edge is less exact than the edge itself. */
    private const val CORNER_NOISE = 2.0
    const val NEAREST = .1
    const val FARTHEST = 10.0

    /** One end: how near it is, as 1 / distance along its ray, and how sure that is. */
    class End(val near: Double, val error: Double) {
        val distance get() = 1 / near
        /** Uncertainty relative to the distance. */
        val relative get() = error / near
    }

    /** [a] and [b] are measured along the rays of the edge in the newest of the sights. */
    class Fix(val a: End, val b: End)

    fun locate(sights: List<EdgeSight>): Fix? {
        if (sights.size < MIN_SIGHTS) return null
        val newest = sights.last()
        return Fix(end(sights, newest, first = true) ?: return null, end(sights, newest, first = false) ?: return null)
    }

    /** How a view limits 1 / distance: value = near * shift + something small that is the same for all the views. */
    private class Row(val shift: Double, val value: Double, val noise: Double) {
        val weight = 1 / (noise * noise)
    }

    /**
     * A point at distance 1 / near along [ray] has to lie on the plane of every view, which is a line
     * in (near, aside): [ray] itself is only as good as the newest image, so it may be a little aside.
     * An edge along which the camera moves stays on the same plane, but its corners do not stay in
     * the same place of it.
     */
    private fun end(sights: List<EdgeSight>, newest: EdgeSight, first: Boolean): End? {
        val ray = if (first) newest.a else newest.b
        fun row(across: Point3d, eye: Point3d, noise: Double) = Row(dot(across, minus(newest.eye, eye)), -dot(across, ray), noise)
        val across = slope(sights.map { sight ->
            // Beyond the part that was seen, the direction of the edge is less certain.
            val place = sight.along(ray)
            val beyond = max(0.0, max(-place, place - 1))
            row(times(sight.normal, if (dot(sight.normal, newest.normal) < 0) -1.0 else 1.0), sight.eye, sight.noise * (1 + 3 * beyond))
        })
        if (!(if (first) newest.tipA else newest.tipB)) return across
        val along = slope(sights.mapNotNull { sight ->
            val same = dot(sight.normal, newest.normal) >= 0
            val corner = if (first == same) sight.a else sight.b
            if (!(if (first == same) sight.tipA else sight.tipB)) return@mapNotNull null
            unit(cross(newest.normal, corner))?.let { row(it, sight.eye, sight.noise * CORNER_NOISE) }
        })
        if (across == null || along == null) return across ?: along
        // When they do not agree, the corner is not a single point of the edge.
        if (abs(across.near - along.near) > 2.5 * hypot(across.error, along.error)) return across
        val trust = 1 / (across.error * across.error)
        val other = 1 / (along.error * along.error)
        return End((across.near * trust + along.near * other) / (trust + other), 1 / sqrt(trust + other))
    }

    private fun slope(all: List<Row>): End? {
        var rows = all
        if (rows.size < MIN_SIGHTS) return null
        while (true) {
            val total = rows.sumOf { it.weight }
            val shift = rows.sumOf { it.weight * it.shift } / total
            val value = rows.sumOf { it.weight * it.value } / total
            val spread = rows.sumOf { it.weight * (it.shift - shift) * (it.shift - shift) }
            if (spread < 1e-3) return null
            val near = rows.sumOf { it.weight * (it.shift - shift) * (it.value - value) } / spread
            val misses = rows.map { abs(it.value - value - near * (it.shift - shift)) / it.noise }
            val worst = misses.indices.maxBy { misses[it] }
            // A few wrong views, such as a neighbouring edge taken for this one, are left out.
            if (misses[worst] > 3 && misses[worst] > 2.5 * misses.sorted()[misses.size / 2] &&
                rows.size > MIN_SIGHTS && rows.size * 3 > all.size * 2) {
                rows = rows.filterIndexed { index, _ -> index != worst }
                continue
            }
            val chi = max(1.0, rows.indices.sumOf { misses[it] * misses[it] } / max(1, rows.size - 2))
            if (near < 1 / FARTHEST || near > 1 / NEAREST) return null
            // Errors of neighbouring frames are alike, so more frames help only up to a point.
            val repeated = max(1.0, rows.size / 8.0)
            val moved = sqrt(spread / total)
            return End(near, sqrt(chi * repeated / spread + (near * POSITION_NOISE / moved).let { it * it } / rows.size))
        }
    }
}
