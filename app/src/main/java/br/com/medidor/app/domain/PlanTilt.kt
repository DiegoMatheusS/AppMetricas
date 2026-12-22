package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/** How crooked a plan is in its image. Most walls of a building are at right angles, so their strokes tell. */
internal object PlanTilt {
    /** Degrees, from -45 to 45, that the walls lean from horizontal and vertical. Zero when no direction stands out. */
    fun degrees(strokes: List<PixelSegment>): Double {
        val leans = strokes.map { lean(it) to it.vector.length }
        val total = leans.sumOf { it.second }
        if (total <= 0) return 0.0
        fun near(angle: Double, reach: Double) = leans.map { (lean, length) -> difference(lean, angle) to length }.filter { abs(it.first) <= reach }
        val peak = (-90 until 90).map { it / 2.0 }.maxByOrNull { angle -> near(angle, 1.0).sumOf { it.second } } ?: return 0.0
        val same = near(peak, 1.5)
        val length = same.sumOf { it.second }
        if (length < total * .4) return 0.0
        return wrap(peak + same.sumOf { it.first * it.second } / length)
    }

    private fun lean(stroke: PixelSegment) = wrap(Math.toDegrees(atan2(stroke.vector.y, stroke.vector.x)))
    private fun difference(a: Double, b: Double) = wrap(a - b)

    /** The same corner of a wall can be read from either of its sides: a quarter turn changes nothing. */
    private fun wrap(degrees: Double) = degrees - 90.0 * (degrees / 90).roundToInt()
}
