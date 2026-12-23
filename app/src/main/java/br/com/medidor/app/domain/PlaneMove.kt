package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.sqrt

/** Where each point of a flat table goes in the picture when the camera moves a little. */
internal data class PlaneMove(
    private val xx: Double, private val xy: Double, private val x: Double,
    private val yx: Double, private val yy: Double, private val y: Double
) {
    companion object {
        val NONE = enlarging(1.0)

        /** From a picture to the same one with this many [times] the size. */
        fun enlarging(times: Double) = PlaneMove(times, 0.0, 0.0, 0.0, times, 0.0)
    }

    /** How many times longer things look. */
    val growth get() = sqrt(abs(xx * yy - xy * yx))

    fun of(point: PlanPixel) = PlanPixel(xx * point.x + xy * point.y + x, yx * point.x + yy * point.y + y)

    /** This move followed by the [next] one. */
    fun then(next: PlaneMove) = PlaneMove(
        next.xx * xx + next.xy * yx, next.xx * xy + next.xy * yy, next.xx * x + next.xy * y + next.x,
        next.yx * xx + next.yy * yx, next.yx * xy + next.yy * yy, next.yx * x + next.yy * y + next.y
    )

    /** The same move in a picture with this many [times] the size. */
    fun scaled(times: Double) = copy(x = x * times, y = y * times)

    /** How far a corner of a picture goes, at most. */
    fun distance(width: Int, height: Int): Double = listOf(PlanPixel(0.0, 0.0), PlanPixel(width.toDouble(), 0.0),
        PlanPixel(0.0, height.toDouble()), PlanPixel(width.toDouble(), height.toDouble())).maxOf { of(it).distanceTo(it) }
}
