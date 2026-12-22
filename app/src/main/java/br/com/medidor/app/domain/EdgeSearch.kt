package br.com.medidor.app.domain

import kotlin.math.max

/**
 * Finds the edges of the object under a touch with a segmentation model that answers for any
 * region of the image. The model always answers something, even for a touch on an empty table, so
 * a new object is only accepted when a closer look from another point of it gives the same shape.
 */
internal class EdgeSearch(private val segment: (region: MaskRegion, touch: Pair<Double, Double>) -> ObjectMask) {
    private companion object {
        /** Side of the closer look, relative to the longest side of the object. */
        const val ZOOM = 1.8
        const val SAME = .9
        /** The object may have moved in the image since it was last seen. */
        const val FOLLOWED = .6
        const val GRID = 64
        const val POINTS = 120
    }

    /**
     * [near]: where the object being followed should be. It is looked for first when it is under the
     * [target]; otherwise only if there is nothing under the [target].
     */
    fun find(width: Int, height: Int, target: Pair<Double, Double>, near: List<Pair<Double, Double>>? = null): MaskOutline.Outline? {
        val known = near?.takeIf { it.size >= 3 }
        return if (known != null && AutomaticContourGeometry.contains(known, target)) follow(width, height, known) ?: recognize(width, height, target)
            else recognize(width, height, target) ?: known?.let { follow(width, height, it) }
    }

    private fun recognize(width: Int, height: Int, target: Pair<Double, Double>): MaskOutline.Outline? {
        if (target.first !in 0.0..width.toDouble() || target.second !in 0.0..height.toDouble()) return null
        val first = MaskOutline.find(segment(MaskRegion.whole(width, height), target), width, height, target) ?: return null
        val inner = middle(first.trace).takeIf { AutomaticContourGeometry.contains(first.trace, it) } ?: target
        val second = MaskOutline.find(segment(around(first.trace), inner), width, height, inner) ?: return null
        return second.takeIf { agreement(first.trace, it.trace) >= SAME }
    }

    private fun follow(width: Int, height: Int, near: List<Pair<Double, Double>>): MaskOutline.Outline? {
        val inner = middle(near).takeIf { AutomaticContourGeometry.contains(near, it) } ?: return null
        val found = MaskOutline.find(segment(around(near), inner), width, height, inner) ?: return null
        return found.takeIf { agreement(near, it.trace) >= FOLLOWED }
    }

    private fun around(points: List<Pair<Double, Double>>): MaskRegion {
        val left = points.minOf { it.first }
        val right = points.maxOf { it.first }
        val top = points.minOf { it.second }
        val bottom = points.maxOf { it.second }
        val side = max(max(right - left, bottom - top), 16.0) * ZOOM
        return MaskRegion((left + right - side) / 2, (top + bottom - side) / 2, side, side)
    }

    /** Area in common over the area of both, 1 when the shapes are equal. */
    private fun agreement(a: List<Pair<Double, Double>>, b: List<Pair<Double, Double>>): Double {
        val first = thinned(a)
        val second = thinned(b)
        val all = first + second
        val left = all.minOf { it.first }
        val top = all.minOf { it.second }
        val stepX = (all.maxOf { it.first } - left) / GRID
        val stepY = (all.maxOf { it.second } - top) / GRID
        var common = 0
        var either = 0
        for (row in 0 until GRID) for (column in 0 until GRID) {
            val point = left + (column + .5) * stepX to top + (row + .5) * stepY
            val inFirst = AutomaticContourGeometry.contains(first, point)
            val inSecond = AutomaticContourGeometry.contains(second, point)
            if (inFirst && inSecond) common++
            if (inFirst || inSecond) either++
        }
        return if (either == 0) 0.0 else common.toDouble() / either
    }

    private fun thinned(points: List<Pair<Double, Double>>) =
        if (points.size <= POINTS) points else List(POINTS) { points[it * points.size / POINTS] }

    private fun middle(points: List<Pair<Double, Double>>): Pair<Double, Double> =
        AutomaticContourGeometry.centroid(points) ?: (points.map { it.first }.average() to points.map { it.second }.average())
}
