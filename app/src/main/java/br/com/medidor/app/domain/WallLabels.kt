package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Chooses where the length of each wall is written, so that no text covers another one. */
internal object WallLabels {
    /** A wall on the drawing and the size of its text. The [first] ones are written whatever they cover. */
    class Label(val start: PlanPixel, val end: PlanPixel, val width: Double, val height: Double, val first: Boolean = false)

    /** The text goes along the wall, turned by [degrees], with its [center] beside it. */
    class Place(val center: PlanPixel, val degrees: Double)

    private class Box(val center: PlanPixel, val halfWidth: Double, val halfHeight: Double) {
        fun covers(other: Box) = abs(center.x - other.center.x) < halfWidth + other.halfWidth &&
            abs(center.y - other.center.y) < halfHeight + other.halfHeight
    }

    /** Longer walls choose first. Null for the texts without a free place; they appear when the plan is enlarged. */
    fun place(labels: List<Label>, gap: Double): List<Place?> {
        val taken = mutableListOf<Box>()
        val places = arrayOfNulls<Place>(labels.size)
        val order = labels.indices.sortedWith(compareByDescending<Int> { labels[it].first }.thenByDescending { labels[it].start.distanceTo(labels[it].end) })
        for (index in order) {
            val label = labels[index]
            val wall = label.end - label.start
            val degrees = readable(Math.toDegrees(atan2(wall.y, wall.x)))
            val turn = Math.toRadians(degrees)
            // Above the text line first, like a dimension in a technical drawing.
            val beside = PlanPixel(sin(turn), -cos(turn)) * (label.height / 2 + gap)
            val halfWidth = (abs(cos(turn)) * label.width + abs(sin(turn)) * label.height) / 2
            val halfHeight = (abs(sin(turn)) * label.width + abs(cos(turn)) * label.height) / 2
            // Away from the middle only while the text stays beside its own wall.
            val room = ((wall.length - label.width) / 2 / wall.length.coerceAtLeast(1e-9)).coerceAtLeast(0.0)
            val along = listOf(0.0, room / 2, -room / 2, room, -room).distinct()
            val options = along.flatMap { shift ->
                val middle = label.start + wall * (.5 + shift)
                listOf(middle + beside, middle - beside)
            }.map { Box(it, halfWidth, halfHeight) }
            val box = options.firstOrNull { option -> taken.none(option::covers) } ?: options.first().takeIf { label.first } ?: continue
            taken += box
            places[index] = Place(box.center, degrees)
        }
        return places.asList()
    }

    /** Never upside down. */
    private fun readable(degrees: Double) = when {
        degrees >= 89.5 -> degrees - 180
        degrees < -90.5 -> degrees + 180
        else -> degrees
    }
}
