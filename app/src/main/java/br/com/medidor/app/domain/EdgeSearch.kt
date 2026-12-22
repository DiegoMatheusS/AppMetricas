package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Finds the edges of the object under a touch with a segmentation model that answers for any
 * region of the image. The model always answers something, even for a touch on an empty table, so
 * a new object is only accepted when a touch on another point of it gives the same shape.
 */
internal class EdgeSearch(private val segment: (region: MaskRegion, touch: Pair<Double, Double>) -> ObjectMask) {
    private companion object {
        /** Side of the closer look, relative to the longest side of the object. */
        const val ZOOM = 1.8
        const val SAME = .9
        /** The object may have moved in the image since it was last seen. */
        const val FOLLOWED = .6
        /** Way to the middle of the object, and the shortest one relative to its size, for the other touch. */
        const val TOWARDS_MIDDLE = .6
        const val SHORTEST = .15
    }

    /**
     * [near]: where the object being followed should be. It is looked for first when it is under the
     * [target]; otherwise only if there is nothing under the [target].
     */
    fun find(width: Int, height: Int, target: Pair<Double, Double>, near: List<Pair<Double, Double>>? = null): MaskOutline.Outline? {
        val known = near?.takeIf { it.size >= 3 }
        return if (known != null && AutomaticContourGeometry.contains(known, target))
            follow(width, height, known, target) ?: recognize(width, height, target)
        else recognize(width, height, target) ?: known?.let { follow(width, height, it, middle(it)) }
    }

    private fun recognize(width: Int, height: Int, target: Pair<Double, Double>): MaskOutline.Outline? {
        if (target.first !in 0.0..width.toDouble() || target.second !in 0.0..height.toDouble()) return null
        val whole = MaskRegion.whole(width, height)
        val first = MaskOutline.find(segment(whole, target), width, height, target) ?: return null
        val other = otherTouch(first.trace, target) ?: return null
        val second = MaskOutline.find(segment(whole, other), width, height, other) ?: return null
        if (AutomaticContourGeometry.agreement(first.trace, second.trace) < SAME) return null
        // Closer, the edges are more precise, but parts of the object may look like objects themselves.
        val closer = MaskOutline.find(segment(around(first.trace), target), width, height, target)
        return closer?.takeIf { AutomaticContourGeometry.agreement(first.trace, it.trace) >= SAME } ?: first
    }

    /** Another point of the same outline, not too close to the [target]. */
    private fun otherTouch(outline: List<Pair<Double, Double>>, target: Pair<Double, Double>): Pair<Double, Double>? {
        val middle = middle(outline)
        val x = (middle.first - target.first) * TOWARDS_MIDDLE
        val y = (middle.second - target.second) * TOWARDS_MIDDLE
        val shortest = sqrt(abs(outline.indices.sumOf { index ->
            val a = outline[index]
            val b = outline[(index + 1) % outline.size]
            a.first * b.second - b.first * a.second
        }) / 2) * SHORTEST
        val moves = listOfNotNull((x to y).takeIf { hypot(x, y) >= shortest }) +
            listOf(shortest to 0.0, -shortest to 0.0, 0.0 to shortest, 0.0 to -shortest)
        return moves.map { target.first + it.first to target.second + it.second }
            .firstOrNull { AutomaticContourGeometry.contains(outline, it) }
    }

    private fun follow(width: Int, height: Int, near: List<Pair<Double, Double>>, touch: Pair<Double, Double>): MaskOutline.Outline? {
        val found = MaskOutline.find(segment(around(near), touch), width, height, touch) ?: return null
        return found.takeIf { AutomaticContourGeometry.agreement(near, it.trace) >= FOLLOWED }
    }

    private fun around(points: List<Pair<Double, Double>>): MaskRegion {
        val left = points.minOf { it.first }
        val right = points.maxOf { it.first }
        val top = points.minOf { it.second }
        val bottom = points.maxOf { it.second }
        val side = max(max(right - left, bottom - top), 16.0) * ZOOM
        return MaskRegion((left + right - side) / 2, (top + bottom - side) / 2, side, side)
    }

    private fun middle(points: List<Pair<Double, Double>>): Pair<Double, Double> =
        AutomaticContourGeometry.centroid(points) ?: (points.map { it.first }.average() to points.map { it.second }.average())
}
