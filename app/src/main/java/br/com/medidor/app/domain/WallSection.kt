package br.com.medidor.app.domain

import kotlin.math.roundToInt

/** What a wall looks like when it is cut across: how much of the cut is drawn, and in how many separate strokes. */
internal class WallSection(val ink: Double, val covered: Double, val strokes: Int) {
    companion object {
        /** Darkness, of 255, from which a pixel is taken as drawn. */
        const val INK = 46

        /** One cut in each column between [start] and [end], [thickness] pixels tall around [offset]. */
        fun along(ink: PlanRaster, start: Int, end: Int, thickness: Double, offset: (Double) -> Double): List<WallSection> =
            (start until end).map { x -> at(ink, x, offset(x + .5), thickness) }

        fun along(ink: PlanRaster, bar: WallBar, thickness: Double = bar.thickness) =
            along(ink, bar.start, bar.end, thickness, bar::offsetAt)

        private fun at(ink: PlanRaster, x: Int, center: Double, thickness: Double): WallSection {
            val top = (center - thickness / 2).roundToInt()
            val bottom = maxOf((center + thickness / 2).roundToInt(), top + 1)
            var sum = 0
            var drawn = 0
            var strokes = 0
            var before = false
            for (y in top until bottom) {
                val value = ink[x, y]
                val on = value > INK
                sum += value
                if (on) drawn++
                if (on && !before) strokes++
                before = on
            }
            val rows = (bottom - top).toDouble()
            return WallSection(sum / 255.0 / rows, drawn / rows, strokes)
        }

        /** Ink across a stroke, in pixels of black: the same for a sharp line and for one blurred by the photo. */
        fun weight(ink: PlanRaster, bar: WallBar): Double =
            along(ink, bar, bar.thickness + BLUR).map { it.ink }.median() * (bar.thickness + BLUR)

        private const val BLUR = 4
    }
}

internal fun List<Double>.median() = if (isEmpty()) 0.0 else sorted()[size / 2]
