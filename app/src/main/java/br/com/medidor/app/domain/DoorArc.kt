package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The rule every architect follows: the leaf of a door is drawn open, with the arc of a circle to show its way. */
internal class DoorArc(private val ink: PlanRaster) {
    /** [leaf] is the width of the door that turns there, in pixels, a little less than its opening. */
    data class Found(val swing: DoorSwing, val leaf: Double)

    /** Null when there is no arc from one side of the opening to the leaf that starts on the other. */
    fun find(start: PlanPixel, end: PlanPixel, wallThickness: Double): Found? {
        val best = listOf(true, false).flatMap { atStart -> listOf(true, false).map { DoorSwing(atStart, it) } }
            .map { it to score(start, end, it, wallThickness) }.maxBy { it.second.first }
        return best.takeIf { it.second.first >= MIN_SCORE }?.let { (swing, fit) -> Found(swing, fit.second) }
    }

    /** The share of the arc that is drawn, for the radius and the place of the hinge that fit best, and that radius. */
    private fun score(start: PlanPixel, end: PlanPixel, swing: DoorSwing, thickness: Double): Pair<Double, Double> {
        val hinge = if (swing.hingeAtStart) start else end
        val closed = ((if (swing.hingeAtStart) end else start) - hinge)
        val width = closed.dot(closed).let { kotlin.math.sqrt(it) }
        val along = closed.unit() ?: return 0.0 to 0.0
        // On the image y grows downwards, so the normal of a wall points to its right.
        val open = along.normal() * (if (swing.toTheRight == swing.hingeAtStart) 1.0 else -1.0)
        val fits = DEPTHS.flatMap { depth -> SHIFTS.flatMap { shift -> SIZES.map { size ->
            val center = hinge + open * (depth * thickness) + along * (shift * width)
            val drawn = ANGLES.count { angle -> dark(center + (along * cos(angle) + open * sin(angle)) * (width * size)) }
            drawn / ANGLES.size.toDouble() to width * size
        } } }
        val best = fits.maxOf { it.first }
        // Neighbouring circles can fit equally well: the right one is in the middle of them.
        return best to fits.filter { it.first == best }.map { it.second }.average()
    }

    private fun dark(place: PlanPixel): Boolean {
        val x = place.x.toInt()
        val y = place.y.toInt()
        return (-1..1).any { dy -> (-1..1).any { dx -> ink[x + dx, y + dy] > PlanRaster.INK } }
    }

    private companion object {
        const val MIN_SCORE = .8
        /** Of the hinge, in thicknesses of the wall and in widths of the opening. */
        val DEPTHS = listOf(-.5, 0.0, .5)
        val SHIFTS = listOf(-.08, 0.0, .08)
        val SIZES = listOf(.86, .93, 1.0, 1.07, 1.14)
        /** Neither end, where the arc meets the wall and the leaf. */
        val ANGLES = (3..15).map { it * PI / 36 }
    }
}
