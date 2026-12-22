package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Position on the floor, in metres. */
data class RoomPoint(val x: Double, val z: Double) {
    fun distanceTo(other: RoomPoint): Double = hypot(x - other.x, z - other.z)
}

/** Closed room with vertical walls and a flat ceiling. The last wall returns to the first corner. */
data class RoomShape(
    val corners: List<RoomPoint>, val height: Double, val openings: List<RoomOpening> = emptyList()
) {
    init {
        require(corners.size in 3..MAXIMUM_CORNERS) { "O cômodo precisa de 3 a $MAXIMUM_CORNERS cantos." }
        require(corners.all { it.x.isFinite() && it.z.isFinite() }) { "Canto inválido." }
        require(height.isFinite() && height in MINIMUM_HEIGHT..MAXIMUM_HEIGHT) { "Altura inválida." }
        require(floorArea > .01) { "Os cantos não formam um cômodo." }
        require(openings.all(::fits)) { "Porta ou janela fora da parede." }
    }

    val walls: List<Pair<RoomPoint, RoomPoint>>
        get() = corners.indices.map { corners[it] to corners[(it + 1) % corners.size] }
    val wallLengths: List<Double> get() = walls.map { (a, b) -> a.distanceTo(b) }
    val perimeter: Double get() = wallLengths.sum()
    val floorArea: Double get() = abs(signedArea)
    /** Without the doors and windows. */
    val wallArea: Double get() = perimeter * height - openings.sumOf { it.area }
    val volume: Double get() = floorArea * height

    internal val signedArea: Double
        get() = corners.indices.sumOf {
            val a = corners[it]
            val b = corners[(it + 1) % corners.size]
            a.x * b.z - b.x * a.z
        } / 2

    /** Turned as little as possible so that the longest wall follows the page, as in a drawn plan. */
    fun straightened(): RoomShape {
        val (a, b) = walls.maxBy { (a, b) -> a.distanceTo(b) }
        val angle = atan2(b.z - a.z, b.x - a.x)
        val turn = Math.round(angle / (PI / 2)) * (PI / 2) - angle
        return copy(corners = corners.map {
            RoomPoint(it.x * cos(turn) - it.z * sin(turn), it.x * sin(turn) + it.z * cos(turn))
        })
    }

    /** Direction from the wall to the inside of the room, with unit length. */
    fun inward(wall: Pair<RoomPoint, RoomPoint>): RoomPoint {
        val side = (if (signedArea > 0) 1 else -1) / wall.first.distanceTo(wall.second)
        return RoomPoint(-(wall.second.z - wall.first.z) * side, (wall.second.x - wall.first.x) * side)
    }

    /** True when the inner face of the wall is turned to a viewer in the given direction. */
    fun innerFaceVisible(wall: Pair<RoomPoint, RoomPoint>, towardX: Double, towardZ: Double): Boolean =
        inward(wall).let { it.x * towardX + it.z * towardZ > 0 }

    /** Both ends of the opening on the floor plan. */
    fun ends(opening: RoomOpening): Pair<RoomPoint, RoomPoint> {
        val wall = walls[opening.wall]
        return wall.at(opening.start) to wall.at(opening.end)
    }

    private fun fits(opening: RoomOpening): Boolean {
        val length = walls.getOrNull(opening.wall)?.let { (a, b) -> a.distanceTo(b) } ?: return false
        return listOf(opening.start, opening.width, opening.sill, opening.height).all { it.isFinite() && it >= 0 } &&
            opening.end <= length + ROUNDING && opening.top <= height + ROUNDING
    }

    companion object {
        const val MAXIMUM_CORNERS = 40
        const val MINIMUM_HEIGHT = 1.2
        const val MAXIMUM_HEIGHT = 8.0
        const val SHORTEST_WALL = .10
        private const val ROUNDING = 1e-6
    }
}

/** Point of the wall at [distance] from its first corner. */
internal fun Pair<RoomPoint, RoomPoint>.at(distance: Double): RoomPoint {
    val share = distance / first.distanceTo(second)
    return RoomPoint(first.x + (second.x - first.x) * share, first.z + (second.z - first.z) * share)
}

/** Rules for the corners while the room is still open. */
object RoomPath {
    const val CLOSING_REACH = .30

    fun closes(corners: List<RoomPoint>, next: RoomPoint): Boolean =
        corners.size >= 3 && next.distanceTo(corners.first()) <= CLOSING_REACH

    /** Null when [next] can be added; otherwise what is wrong with it. */
    fun problem(corners: List<RoomPoint>, next: RoomPoint): String? {
        val last = corners.lastOrNull() ?: return null
        return when {
            corners.size >= RoomShape.MAXIMUM_CORNERS -> "Limite de cantos atingido. Volte ao primeiro canto."
            corners.any { it.distanceTo(next) < RoomShape.SHORTEST_WALL } -> "Aponte para o próximo canto."
            crosses(corners, last, next) -> "Esta parede cruza outra. Confira o canto."
            else -> null
        }
    }

    /** Angle between the last wall and the one that would end at [next], in whole degrees. */
    fun angle(corners: List<RoomPoint>, next: RoomPoint): Int? {
        if (corners.size < 2) return null
        val (before, corner) = corners.takeLast(2)
        val turn = atan2(before.z - corner.z, before.x - corner.x) - atan2(next.z - corner.z, next.x - corner.x)
        return Math.round(Math.toDegrees(acos(cos(turn).coerceIn(-1.0, 1.0)))).toInt()
    }

    /** The wall that closes the room must not cross the others either. */
    fun canClose(corners: List<RoomPoint>): Boolean = corners.size >= 3 &&
        !crosses(corners.drop(1), corners.last(), corners.first())

    /** Ignores the wall that ends at [from], which always touches the new one. */
    private fun crosses(corners: List<RoomPoint>, from: RoomPoint, to: RoomPoint): Boolean =
        corners.zipWithNext().dropLast(1).any { (a, b) -> intersects(a, b, from, to) }

    private fun intersects(a: RoomPoint, b: RoomPoint, c: RoomPoint, d: RoomPoint): Boolean {
        fun side(p: RoomPoint, q: RoomPoint, r: RoomPoint) = (q.x - p.x) * (r.z - p.z) - (q.z - p.z) * (r.x - p.x)
        return side(a, b, c) * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0
    }
}
