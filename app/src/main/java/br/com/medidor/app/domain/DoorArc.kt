package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The rule every architect follows: the leaf of a door is drawn open, with the arc of a circle to show its way. */
internal class DoorArc(private val ink: PlanRaster) {
    /** [leaf] is the width of the door that turns there, in pixels, a little less than its opening. */
    data class Found(val swing: DoorSwing, val leaf: Double)

    /** Null when there is no arc from one side of the opening to the leaf that starts on the other, or two that meet halfway. */
    fun find(start: PlanPixel, end: PlanPixel, wallThickness: Double): Found? {
        val sides = listOf(true, false)
        val single = sides.flatMap { atStart -> sides.map { DoorSwing(atStart, it) } }
            .map { it to score(start, end, it, wallThickness) }.maxBy { it.second.first }
        if (single.second.first >= MIN_SCORE) return Found(single.first, single.second.second)
        val middle = (start + end) * .5
        return sides.map { side ->
            val leaves = listOf(score(start, middle, DoorSwing(true, side), wallThickness), score(middle, end, DoorSwing(false, side), wallThickness))
            leaves.minOf { it.first } to Found(DoorSwing(true, side, DoorLeaf.DOUBLE), leaves.map { it.second }.average())
        }.maxBy { it.first }.takeIf { it.first >= MIN_SCORE }?.second
    }

    /**
     * The same for a door drawn over a wall that goes on under it. Nothing else says that there is a door, so nearly
     * all of the arc has to be there, around a floor without anything on it: the corner of a counter is not a door.
     */
    fun findOver(hinge: PlanPixel, end: PlanPixel, toTheRight: Boolean, wallThickness: Double): Found? {
        val swing = DoorSwing(true, toTheRight)
        val along = end - hinge
        val open = along.normal() * if (toTheRight) 1.0 else -1.0
        // Beyond the paint of the wall itself.
        val floor = ANGLES.flatMap { angle -> INSIDE.filter { along.length * sin(angle) * it > wallThickness * CLEAR_OF_WALL }
            .map { hinge + (along * cos(angle) + open * sin(angle)) * it } }
        if (floor.count(::dark) > floor.size * (1 - SURE_SCORE)) return null
        return score(hinge, end, swing, wallThickness).takeIf { it.first >= SURE_SCORE }?.let { Found(swing, it.second) }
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
            val drawn = ANGLES.count { angle ->
                val radius = (along * cos(angle) + open * sin(angle)) * (width * size)
                // Between other lines, such as the boards of a deck, there is always something dark.
                dark(center + radius) && !(dark(center + radius * (1 - AROUND)) && dark(center + radius * (1 + AROUND)))
            }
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
        const val SURE_SCORE = .95
        /** Of the floor inside an arc, compared to its radius. */
        val INSIDE = listOf(.4, .55, .7)
        const val CLEAR_OF_WALL = .8
        /** Of the hinge, in thicknesses of the wall and in widths of the opening. */
        val DEPTHS = listOf(-.5, 0.0, .5)
        val SHIFTS = listOf(-.08, 0.0, .08)
        val SIZES = listOf(.86, .93, 1.0, 1.07, 1.14)
        /** How far from the arc there has to be blank paper, on one side at least, compared to its radius. */
        const val AROUND = .15
        /** Neither end, where the arc meets the wall and the leaf. */
        val ANGLES = (3..15).map { it * PI / 36 }
    }
}
