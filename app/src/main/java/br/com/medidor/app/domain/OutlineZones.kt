package br.com.medidor.app.domain

/**
 * Splits the image around an outline: well inside the object, on its edges, where readings mix the
 * object with what is behind it, and just outside, on whatever it rests on.
 */
internal class OutlineZones(private val outline: List<Pair<Double, Double>>) {
    enum class Zone { INSIDE, EDGE, AROUND, AWAY }

    private companion object {
        const val INNER = .85
        const val OUTER = 1.15
        const val FARTHEST = 1.7
    }

    private val center = AutomaticContourGeometry.centroid(outline)

    fun of(x: Double, y: Double): Zone {
        val middle = center ?: return Zone.AWAY
        return when {
            within(x, y, middle, INNER) -> Zone.INSIDE
            within(x, y, middle, OUTER) -> Zone.EDGE
            within(x, y, middle, FARTHEST) -> Zone.AROUND
            else -> Zone.AWAY
        }
    }

    /** Evenly spaced points over the object and its surroundings. */
    fun grid(size: Int): List<Pair<Double, Double>> {
        val (cx, cy) = center ?: return emptyList()
        val left = cx + (outline.minOf { it.first } - cx) * FARTHEST
        val right = cx + (outline.maxOf { it.first } - cx) * FARTHEST
        val top = cy + (outline.minOf { it.second } - cy) * FARTHEST
        val bottom = cy + (outline.maxOf { it.second } - cy) * FARTHEST
        return List(size * size) {
            left + (right - left) * (it % size + .5) / size to top + (bottom - top) * (it / size + .5) / size
        }
    }

    /** True inside the outline enlarged around its middle by [scale]. */
    private fun within(x: Double, y: Double, middle: Pair<Double, Double>, scale: Double): Boolean {
        val px = middle.first + (x - middle.first) / scale
        val py = middle.second + (y - middle.second) / scale
        var inside = false
        for (index in outline.indices) {
            val (ax, ay) = outline[index]
            val (bx, by) = outline[(index + 1) % outline.size]
            if ((ay > py) != (by > py) && px < (bx - ax) * (py - ay) / (by - ay) + ax) inside = !inside
        }
        return inside
    }
}
