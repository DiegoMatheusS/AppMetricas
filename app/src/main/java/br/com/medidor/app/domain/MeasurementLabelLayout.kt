package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot

/** Places the measurement captions so that they stay on screen and never cover each other. */
internal object MeasurementLabelLayout {
    /** [x], [y]: wanted center. [outX], [outY]: preferred direction to move away from the object. */
    data class Label(val x: Float, val y: Float, val halfWidth: Float, val halfHeight: Float,
        val outX: Float = 0f, val outY: Float = 0f)

    /**
     * Centers in the order of [labels]; earlier labels have priority. Null when a caption belongs
     * to something outside the screen or no free place exists near it. With many of them, [steps] keeps
     * each one close enough to tell what it is about.
     */
    fun place(labels: List<Label>, width: Float, height: Float, gap: Float, steps: Int = 5): List<Pair<Float, Float>?> {
        val placed = mutableListOf<Pair<Label, Pair<Float, Float>>>()
        return labels.map { label ->
            if (label.x !in 0f..width || label.y !in 0f..height ||
                label.halfWidth * 2 > width || label.halfHeight * 2 > height) return@map null
            val norm = hypot(label.outX, label.outY)
            val dx = if (norm > 0) label.outX / norm else 0f
            val dy = if (norm > 0) label.outY / norm else -1f
            val step = label.halfHeight + gap
            val offsets = (0..steps).flatMap { ring ->
                val d = step * ring
                if (ring == 0) listOf(0f to 0f)
                else listOf(dx * d to dy * d, -dx * d to -dy * d, -dy * d to dx * d, dy * d to -dx * d)
            }
            offsets.asSequence().map { (ox, oy) ->
                (label.x + ox).coerceIn(label.halfWidth, width - label.halfWidth) to
                    (label.y + oy).coerceIn(label.halfHeight, height - label.halfHeight)
            }.firstOrNull { (x, y) ->
                placed.none { (other, center) ->
                    abs(center.first - x) < other.halfWidth + label.halfWidth + gap &&
                        abs(center.second - y) < other.halfHeight + label.halfHeight + gap
                }
            }?.also { placed += label to it }
        }
    }
}
