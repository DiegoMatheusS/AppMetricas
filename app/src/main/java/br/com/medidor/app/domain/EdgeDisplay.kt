package br.com.medidor.app.domain

import kotlin.math.hypot

/** Chooses what is drawn over the camera, so the screen shows the edges and not a tangle of lines. */
internal object EdgeDisplay {
    /** Measures relative to the shorter side of the view. */
    private const val SHORTEST = .05f
    private const val SHORTEST_LABEL = .1f
    private const val AIM_REACH = .08f
    /** The edge that was under the crosshair stays chosen until another one is clearly closer. */
    private const val KEEP = 1.4f
    private const val MOST = 48

    /** A line of the view, in pixels. */
    class Line(val id: Int, val ax: Float, val ay: Float, val bx: Float, val by: Float) {
        fun distance(x: Float, y: Float): Float {
            val dx = bx - ax
            val dy = by - ay
            val size = dx * dx + dy * dy
            val part = if (size <= 0) 0f else (((x - ax) * dx + (y - ay) * dy) / size).coerceIn(0f, 1f)
            return hypot(ax + dx * part - x, ay + dy * part - y)
        }
    }

    /** The part of the line inside a view, or null when it does not cross it. */
    fun inside(line: Line, width: Int, height: Int): Line? {
        var from = 0f
        var to = 1f
        for ((start, change, limit) in listOf(Triple(line.ax, line.bx - line.ax, width), Triple(line.ay, line.by - line.ay, height))) {
            if (change == 0f) { if (start < 0 || start > limit) return null else continue }
            val first = -start / change
            val second = (limit - start) / change
            from = maxOf(from, minOf(first, second))
            to = minOf(to, maxOf(first, second))
        }
        if (to <= from) return null
        return Line(line.id, line.ax + (line.bx - line.ax) * from, line.ay + (line.by - line.ay) * from,
            line.ax + (line.bx - line.ax) * to, line.ay + (line.by - line.ay) * to)
    }

    /** The lines worth drawing, the longest first. */
    fun worth(lines: List<Line>, width: Int, height: Int): List<Line> {
        val shortest = minOf(width, height) * SHORTEST
        return lines.mapNotNull { inside(it, width, height) }.map { it to length(it) }
            .filter { it.second >= shortest }.sortedByDescending { it.second }.take(MOST).map { it.first }
    }

    fun labelled(line: Line, width: Int, height: Int) = length(line) >= minOf(width, height) * SHORTEST_LABEL

    /** The line under the crosshair, in the middle of the view. */
    fun aimed(lines: List<Line>, width: Int, height: Int, before: Int?): Int? {
        val reach = minOf(width, height) * AIM_REACH
        fun distance(line: Line) = line.distance(width / 2f, height / 2f)
        val closest = lines.minByOrNull(::distance)?.takeIf { distance(it) <= reach } ?: return null
        val kept = lines.firstOrNull { it.id == before }
        return if (kept != null && distance(kept) <= minOf(reach * KEEP, distance(closest) + reach / 3)) kept.id else closest.id
    }

    private fun length(line: Line) = hypot(line.bx - line.ax, line.by - line.ay)
}
