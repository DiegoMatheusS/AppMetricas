package br.com.medidor.app.domain

import kotlin.math.sqrt

/**
 * Approximate uncertainty shown next to a camera measurement. The scale and placement parts are
 * cautious working assumptions, not a calibration of the device; the spread comes from the
 * readings themselves.
 */
internal object MeasurementMargin {
    /** Error of the whole scale, and of placing each end for every meter of distance to it. */
    private class Source(val scale: Double, val placement: Double)
    private val PLANE = Source(scale = .01, placement = .002)
    private val DEPTH = Source(scale = .02, placement = .005)
    private const val SMALLEST_PLACEMENT = .001

    /**
     * Everything in meters. [distance]: from the camera to the object. [spread]: how much recent
     * readings of the same length differ. [fromDepth]: no tracked plane supports the measurement.
     * [scaleError]: known relative uncertainty of the distance, when it is worse than usual.
     * [stretches]: how many lengths, each with its own ends, were added up in [length].
     */
    fun length(length: Double, distance: Double, spread: Double, fromDepth: Boolean, scaleError: Double = 0.0,
               stretches: Int = 1): Double? {
        if (!length.isFinite() || length <= 0 || !distance.isFinite() || distance < 0 || !spread.isFinite() || spread < 0 ||
            !scaleError.isFinite() || scaleError < 0 || stretches < 1) return null
        val source = if (fromDepth) DEPTH else PLANE
        val scale = length * maxOf(source.scale, scaleError)
        val placement = maxOf(SMALLEST_PLACEMENT, distance * source.placement)
        return sqrt(scale * scale + placement * placement * stretches + spread * spread)
    }

    /** An area in m². Both of its sides are usually wrong in the same direction, so their errors add up. */
    fun area(area: Double, distance: Double, spread: Double, fromDepth: Boolean, scaleError: Double = 0.0): Double? {
        if (!area.isFinite() || area <= 0) return null
        val side = sqrt(area)
        return length(side, distance, spread, fromDepth, scaleError)?.let { 2 * side * it }
    }
}
