package br.com.medidor.app.domain

import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Approximate uncertainty shown next to a measurement. The fixed parts are cautious working
 * assumptions, not a calibration of the device; the spread comes from the readings themselves.
 */
internal object MeasurementMargin {
    private const val PLANE_SCALE = .01
    private const val DEPTH_SCALE = .02
    private const val PLACEMENT_METERS = .002

    /** [spread]: how much recent readings of the same length differed from the shown value. */
    fun lengthMeters(length: Double, spread: Double, fromDepth: Boolean): Double? {
        if (!length.isFinite() || length <= 0 || !spread.isFinite() || spread < 0) return null
        val scale = length * if (fromDepth) DEPTH_SCALE else PLANE_SCALE
        return sqrt(scale * scale + PLACEMENT_METERS * PLACEMENT_METERS + spread * spread)
    }

    /** Area grows with two sides, each with its own relative uncertainty. */
    fun area(area: Double, sides: List<Double>, sideMargin: Double): Double? {
        val typical = sqrt(area)
        if (!typical.isFinite() || typical <= 0 || sides.isEmpty() || !sideMargin.isFinite()) return null
        return area * hypot(sideMargin / typical, sideMargin / typical)
    }
}
