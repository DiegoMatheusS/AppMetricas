package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Position on a wall seen from inside: distance from its first corner and height above the floor, in metres. */
data class WallPoint(val along: Double, val up: Double)

/** Door or window. [wall] is an index in [RoomShape.walls] and [start] the distance from the first corner of that wall. */
data class RoomOpening(
    val wall: Int, val type: OpeningType,
    val start: Double, val width: Double, val sill: Double, val height: Double
) {
    val end: Double get() = start + width
    val top: Double get() = sill + height
    val area: Double get() = width * height

    fun overlaps(other: RoomOpening): Boolean =
        wall == other.wall && start < other.end && other.start < end && sill < other.top && other.sill < top

    /** Kept inside a wall that changed a little after the opening was marked. */
    internal fun within(length: Double, roomHeight: Double): RoomOpening {
        val width = min(width, length)
        val sill = min(sill, roomHeight)
        return copy(start = start.coerceIn(0.0, length - width), width = width, sill = sill, height = min(height, roomHeight - sill))
    }

    companion object {
        private const val SMALLEST_SIDE = .30
        /** Lower than this, the opening reaches the floor: nobody aims exactly at the threshold of a door. */
        private const val DOOR_SILL = .15

        /** Opening between two opposite corners, in any order. */
        fun between(wall: Int, first: WallPoint, second: WallPoint): RoomOpening {
            val bottom = min(first.up, second.up)
            val door = bottom < DOOR_SILL
            val sill = if (door) 0.0 else bottom
            return RoomOpening(wall, if (door) OpeningType.DOOR else OpeningType.WINDOW, min(first.along, second.along),
                abs(first.along - second.along), sill, max(first.up, second.up) - sill)
        }

        /** Null when [next] can be added; otherwise what is wrong with it. */
        fun problem(marked: List<RoomOpening>, next: RoomOpening): String? = when {
            next.width < SMALLEST_SIDE || next.height < SMALLEST_SIDE -> "Agora mire no canto oposto, na diagonal."
            marked.any(next::overlaps) -> "Já existe uma porta ou janela aqui."
            else -> null
        }
    }
}
