package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Keeps only the real corners of an outline, so straight lines can join them. Small dents and the
 * short edge of a rounded or cut corner come from the image, not from the shape of the object.
 */
internal object OutlineCorners {
    /** Part of the whole area that one correction, and all of them together, may change. */
    private const val ONE = .008
    private const val ALL = .025

    fun simplified(corners: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        val area = abs(area(corners))
        if (corners.size <= 3 || area < 1e-9) return corners
        var points = corners
        var changed = 0.0
        while (points.size > 3) {
            // A dent leaves with its point; only then may two edges be extended to the corner they lost.
            val (next, cost) = points.indices.map { without(points, it) }.minBy { it.second }.takeIf { it.second <= area * ONE }
                ?: points.indices.mapNotNull { extended(points, it) }.minByOrNull { it.second } ?: break
            changed += cost
            if (cost > area * ONE || changed > area * ALL) break
            points = next
        }
        return points
    }

    /** Joins the neighbours of a corner directly. */
    private fun without(points: List<Pair<Double, Double>>, index: Int): Pair<List<Pair<Double, Double>>, Double> {
        val before = points[(index + points.size - 1) % points.size]
        val after = points[(index + 1) % points.size]
        return points.filterIndexed { at, _ -> at != index } to abs(area(listOf(before, points[index], after)))
    }

    /** Extends the edges on both sides of the edge that starts at [index] until they meet. */
    private fun extended(points: List<Pair<Double, Double>>, index: Int): Pair<List<Pair<Double, Double>>, Double>? {
        if (points.size < 5) return null
        val end = (index + 1) % points.size
        val a = points[index]
        val b = points[end]
        val before = points[(index + points.size - 1) % points.size]
        val after = points[(end + 1) % points.size]
        val ax = a.first - before.first
        val ay = a.second - before.second
        val bx = b.first - after.first
        val by = b.second - after.second
        val cross = ax * by - ay * bx
        if (abs(cross) < hypot(ax, ay) * hypot(bx, by) * .2) return null
        val alongA = ((b.first - a.first) * by - (b.second - a.second) * bx) / cross
        val alongB = ((b.first - a.first) * ay - (b.second - a.second) * ax) / cross
        if (alongA < 0 || alongB < 0) return null
        val corner = a.first + ax * alongA to a.second + ay * alongA
        val next = points.mapIndexedNotNull { at, point -> if (at == index) corner else point.takeIf { at != end } }
        return next to abs(area(listOf(a, corner, b)))
    }

    private fun area(points: List<Pair<Double, Double>>) = points.indices.sumOf {
        val (x, y) = points[it]
        val (nextX, nextY) = points[(it + 1) % points.size]
        x * nextY - nextX * y
    } / 2
}
