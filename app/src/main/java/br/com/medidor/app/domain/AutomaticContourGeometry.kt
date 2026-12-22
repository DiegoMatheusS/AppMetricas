package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot

/** Central sections follow an arbitrary display direction, including a tilted camera. */
internal object AutomaticContourGeometry {
    fun axisEndpoints(polygon: List<Pair<Double, Double>>, vertical: Boolean): List<Pair<Double, Double>>? =
        axisEndpoints(polygon, if (vertical) 0.0 to 1.0 else 1.0 to 0.0)

    fun axisEndpoints(
        polygon: List<Pair<Double, Double>>, direction: Pair<Double, Double>
    ): List<Pair<Double, Double>>? {
        if (polygon.size < 3 || polygon.any { !it.first.isFinite() || !it.second.isFinite() }) return null
        val norm = hypot(direction.first, direction.second)
        if (!norm.isFinite() || norm < 1e-8) return null
        val dx = direction.first / norm
        val dy = direction.second / norm
        val (cx, cy) = centroid(polygon) ?: return null
        val positions = mutableListOf<Double>()
        for (index in polygon.indices) {
            val a = polygon[index]
            val b = polygon[(index + 1) % polygon.size]
            val an = -(a.first - cx) * dy + (a.second - cy) * dx
            val bn = -(b.first - cx) * dy + (b.second - cy) * dx
            if (abs(bn - an) < 1e-8 || minOf(an, bn) > 0 || maxOf(an, bn) <= 0) continue
            val fraction = -an / (bn - an)
            val x = a.first + fraction * (b.first - a.first)
            val y = a.second + fraction * (b.second - a.second)
            positions += (x - cx) * dx + (y - cy) * dy
        }
        val ordered = positions.sorted()
        if (ordered.size < 2 || ordered.size % 2 != 0) return null
        // Select a filled interval containing the centroid, preserving concave gaps.
        for (index in ordered.indices step 2) {
            val low = ordered[index]
            val high = ordered[index + 1]
            if (low <= 0 && high >= 0 && high - low > 1e-6)
                return listOf((cx + dx * low) to (cy + dy * low), (cx + dx * high) to (cy + dy * high))
        }
        return null
    }

    fun contains(polygon: List<Pair<Double, Double>>, point: Pair<Double, Double>): Boolean {
        var inside = false
        var before = polygon.lastOrNull() ?: return false
        for (corner in polygon) {
            if ((corner.second > point.second) != (before.second > point.second) && point.first < corner.first +
                (before.first - corner.first) * (point.second - corner.second) / (before.second - corner.second)) inside = !inside
            before = corner
        }
        return inside
    }

    /** Area in common over the area of both, 1 when the shapes are equal. */
    fun agreement(a: List<Pair<Double, Double>>, b: List<Pair<Double, Double>>): Double {
        val first = thinned(a, 120)
        val second = thinned(b, 120)
        val all = first + second
        val left = all.minOf { it.first }
        val top = all.minOf { it.second }
        val cells = 64
        val stepX = (all.maxOf { it.first } - left) / cells
        val stepY = (all.maxOf { it.second } - top) / cells
        var common = 0
        var either = 0
        for (row in 0 until cells) for (column in 0 until cells) {
            val point = left + (column + .5) * stepX to top + (row + .5) * stepY
            val inFirst = contains(first, point)
            val inSecond = contains(second, point)
            if (inFirst && inSecond) common++
            if (inFirst || inSecond) either++
        }
        return if (either == 0) 0.0 else common.toDouble() / either
    }

    /** At most [count] points, evenly spread along the outline. */
    fun thinned(points: List<Pair<Double, Double>>, count: Int) =
        if (points.size <= count) points else List(count) { points[it * points.size / count] }

    fun centroid(polygon: List<Pair<Double, Double>>): Pair<Double, Double>? {
        if (polygon.size < 3 || polygon.any { !it.first.isFinite() || !it.second.isFinite() }) return null
        var twiceArea = 0.0
        var weightedX = 0.0
        var weightedY = 0.0
        for (index in polygon.indices) {
            val a = polygon[index]
            val b = polygon[(index + 1) % polygon.size]
            val cross = a.first * b.second - b.first * a.second
            twiceArea += cross
            weightedX += (a.first + b.first) * cross
            weightedY += (a.second + b.second) * cross
        }
        if (!twiceArea.isFinite() || abs(twiceArea) < 1e-8) return null
        return weightedX / (3 * twiceArea) to weightedY / (3 * twiceArea)
    }

}
