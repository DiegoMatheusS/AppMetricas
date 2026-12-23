package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** How the leaf of a door moves. */
enum class DoorLeaf { SINGLE, DOUBLE, SLIDING }

/** To which side a door opens, seen by who follows its wall from the start to the end. */
data class DoorSwing(val hingeAtStart: Boolean, val toTheRight: Boolean, val leaf: DoorLeaf = DoorLeaf.SINGLE)

/** The way doors and windows are drawn on a plan: the leaf open, with the arc of its movement, and the glass in the wall. */
internal object OpeningSymbol {
    /** Of half a window, compared to its width; only for a symbol without a wall around it. */
    private const val GLASS = .07
    private const val RAIL = .04
    private const val ARC_STEPS = 12

    /**
     * Lines with the opening from 0 to 1 along x and the right side of its wall toward positive y. Without a
     * [swing] nobody knows how the door opens, and there is nothing to draw in the passage.
     */
    fun lines(type: OpeningType, swing: DoorSwing?): List<List<PlanPixel>> = when {
        type == OpeningType.WINDOW -> listOf(-GLASS, 0.0, GLASS).map { listOf(PlanPixel(0.0, it), PlanPixel(1.0, it)) } +
            listOf(0.0, 1.0).map { listOf(PlanPixel(it, -GLASS), PlanPixel(it, GLASS)) }
        swing == null -> emptyList()
        else -> swing.lines()
    }

    private fun DoorSwing.lines(): List<List<PlanPixel>> {
        val side = if (toTheRight) 1.0 else -1.0
        return when (leaf) {
            DoorLeaf.SINGLE -> leaf(if (hingeAtStart) 0.0 else 1.0, if (hingeAtStart) 1.0 else -1.0, side)
            DoorLeaf.DOUBLE -> leaf(0.0, .5, side) + leaf(1.0, -.5, side)
            // Two panels that slide one behind the other.
            DoorLeaf.SLIDING -> listOf(listOf(PlanPixel(0.0, -RAIL), PlanPixel(.55, -RAIL)),
                listOf(PlanPixel(.45, RAIL), PlanPixel(1.0, RAIL)))
        }
    }

    /** The leaf and its arc, from [hinge]; [width] is negative when the closed leaf points back to the start. */
    private fun leaf(hinge: Double, width: Double, side: Double): List<List<PlanPixel>> {
        val size = abs(width)
        return listOf(listOf(PlanPixel(hinge, 0.0), PlanPixel(hinge, side * size)),
            (0..ARC_STEPS).map { it * PI / 2 / ARC_STEPS }.map { PlanPixel(hinge + width * cos(it), side * size * sin(it)) })
    }
}
