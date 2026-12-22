package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max

/**
 * Keeps the outline measured by the moving camera up to date without ever freezing it.
 * Observations of the same object are combined corner by corner with a median, so the reading
 * settles while the camera moves; another object replaces it after two consecutive observations.
 * Used only from the renderer thread.
 */
internal class LiveShapeTracker(
    private val window: Int = 8,
    private val requiredSamples: Int = 3,
    private val holdMillis: Long = 1500
) {
    init { require(requiredSamples in 2..window) }

    private val samples = mutableListOf<List<Point3d>>()
    private var candidate: List<Point3d>? = null
    private var lastSeenAt = 0L

    /** Corners in world coordinates, or null when no object is being measured. */
    var shape: List<Point3d>? = null
        private set

    /** True when recent observations agree on the length of every side. */
    val stable: Boolean get() {
        val current = shape ?: return false
        if (samples.size < requiredSamples) return false
        return samples.takeLast(requiredSamples).all { sample ->
            sides(current).all { index ->
                val next = (index + 1) % current.size
                val expected = MeshGeometry.distance(current[index], current[next])
                abs(MeshGeometry.distance(sample[index], sample[next]) - expected) <= max(.005, expected * .025)
            }
        }
    }

    /** Largest typical disagreement, in meters, between the shown sides and the recent readings. */
    val spread: Double get() {
        val current = shape ?: return 0.0
        return sides(current).maxOf { index ->
            val next = (index + 1) % current.size
            val expected = MeshGeometry.distance(current[index], current[next])
            samples.map { abs(MeshGeometry.distance(it[index], it[next]) - expected) }.sorted()[samples.size / 2]
        }
    }

    fun reset() {
        samples.clear()
        candidate = null
        shape = null
        lastSeenAt = 0L
    }

    fun observe(points: List<Point3d>, nowMillis: Long) {
        if (points.size !in 2..12 || points.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() }) {
            miss(nowMillis)
            return
        }
        miss(nowMillis)
        val current = shape
        if (current == null) {
            replace(points, nowMillis)
            return
        }
        val aligned = matching(points, current)
        if (aligned != null) {
            candidate = null
            samples += aligned
            if (samples.size > window) samples.removeAt(0)
            shape = median(samples)
            lastSeenAt = nowMillis
            return
        }
        // One odd contour (a reflection, a hand) must not make the lines jump.
        val pending = candidate
        if (pending != null && matching(points, pending) != null) replace(points, nowMillis)
        else candidate = points.toList()
    }

    /** Nothing was measured in this frame; the lines stay briefly and then disappear. */
    fun miss(nowMillis: Long) {
        if (shape != null && nowMillis - lastSeenAt > holdMillis) reset()
    }

    private fun replace(points: List<Point3d>, nowMillis: Long) {
        samples.clear()
        samples += points.toList()
        candidate = null
        shape = points.toList()
        lastSeenAt = nowMillis
    }

    /** Two points are a single line; three or more close an outline. */
    private fun sides(points: List<Point3d>) = if (points.size == 2) 0..0 else points.indices

    private fun matching(points: List<Point3d>, reference: List<Point3d>): List<Point3d>? {
        if (points.size != reference.size) return null
        val span = reference.maxOf { a -> reference.maxOf { b -> MeshGeometry.distance(a, b) } }
        val aligned = CornerAlignment.align(points, reference, closed = points.size > 2)
        val tolerance = max(.015, span * .06)
        return aligned.takeIf { it.indices.all { i -> MeshGeometry.distance(it[i], reference[i]) <= tolerance } }
    }

    private fun median(values: List<List<Point3d>>): List<Point3d> = values.first().indices.map { index ->
        fun middle(axis: (Point3d) -> Double): Double {
            val ordered = values.map { axis(it[index]) }.sorted()
            val half = ordered.size / 2
            return if (ordered.size % 2 == 1) ordered[half] else (ordered[half - 1] + ordered[half]) / 2
        }
        Point3d(middle { it.x }, middle { it.y }, middle { it.z })
    }
}

/** The detector may start the same contour at another corner or walk it the other way around. */
internal object CornerAlignment {
    fun align(points: List<Point3d>, reference: List<Point3d>, closed: Boolean): List<Point3d> {
        val candidates = if (closed) {
            listOf(points, points.reversed()).flatMap { order ->
                order.indices.map { shift -> List(order.size) { order[(it + shift) % order.size] } }
            }
        } else listOf(points, points.reversed())
        return candidates.minBy { candidate ->
            reference.indices.sumOf { MeshGeometry.distance(reference[it], candidate[it]) }
        }
    }
}
