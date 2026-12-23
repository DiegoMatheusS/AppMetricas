package br.com.medidor.app.domain

import kotlin.math.abs

/** A door or a window that is not in a wall. [leftHanded]: the hinge is at the left of who goes out through it. */
internal data class OpeningPiece(
    val type: OpeningType, val widthMeters: Double, val sillMeters: Double, val heightMeters: Double,
    val leaf: DoorLeaf? = null, val leftHanded: Boolean = true,
    /** The side it opened to in the wall it came from, kept until it clearly goes to the other side. */
    val toTheRight: Boolean? = null
) {
    /** As it is drawn with nothing around it: along x, opening upward. */
    val swing: DoorSwing? get() = leaf?.let { DoorSwing(hingeAtStart = leftHanded, toTheRight = false, it) }

    companion object {
        fun of(opening: PlanOpening) = OpeningPiece(opening.type, opening.widthMeters, opening.sillMeters, opening.heightMeters,
            opening.swing?.leaf, opening.swing?.let { it.hingeAtStart != it.toTheRight } ?: true, opening.swing?.toTheRight)
    }
}

/** What can be dragged to the walls. */
internal enum class OpeningModel(val label: String, val description: String, val piece: OpeningPiece) {
    LEFT_DOOR("Esquerda", "Porta com dobradiça à esquerda", OpeningPiece(OpeningType.DOOR, .8, 0.0, 2.1, DoorLeaf.SINGLE, leftHanded = true)),
    RIGHT_DOOR("Direita", "Porta com dobradiça à direita", OpeningPiece(OpeningType.DOOR, .8, 0.0, 2.1, DoorLeaf.SINGLE, leftHanded = false)),
    DOUBLE_DOOR("Dupla", "Porta dupla", OpeningPiece(OpeningType.DOOR, 1.4, 0.0, 2.1, DoorLeaf.DOUBLE)),
    SLIDING_DOOR("Correr", "Porta de correr", OpeningPiece(OpeningType.DOOR, 1.5, 0.0, 2.1, DoorLeaf.SLIDING)),
    WINDOW("Janela", "Janela", OpeningPiece(OpeningType.WINDOW, 1.2, .9, 1.2))
}

/** Pulls doors and windows to the walls, and only to them. */
internal object OpeningMagnet {
    /** Narrower than this, a door or window is not worth squeezing into a short wall. */
    private const val NARROWEST = .4
    private const val SPARE = .01
    /** So close to the middle of the wall, compared to the reach, the side of the touch means nothing. */
    private const val ON_THE_WALL = .35

    /**
     * The [piece] in the wall nearest to [place], up to [reach] pixels away. Doors open to the side where [place] is.
     * Where another opening already is, it goes beside it. Null when no wall is near or there is no room.
     */
    fun snap(floor: PlanFloor, piece: OpeningPiece, place: PlanPoint, reach: Double): PlanOpening? {
        val target = floor.pixel(place)
        return floor.walls.indices.map { it to floor.segment(floor.walls[it]).distanceTo(target) }
            .filter { it.second <= reach }.sortedBy { it.second }
            .firstNotNullOfOrNull { (wall, _) -> fit(floor, piece, wall, target, reach * ON_THE_WALL) }
    }

    /** The opening under a touch. */
    fun at(floor: PlanFloor, place: PlanPoint, reach: Double): Int? {
        val target = floor.pixel(place)
        fun distance(index: Int): Double? {
            val opening = floor.openings[index]
            val range = FloorPlanMath.openingRange(floor, opening) ?: return null
            val length = wallLength(floor, opening.wallIndex) ?: return null
            val wall = floor.segment(floor.walls[opening.wallIndex])
            return PixelSegment(wall.at(range.start / length), wall.at(range.endInclusive / length)).distanceTo(target)
        }
        return floor.openings.indices.mapNotNull { index -> distance(index)?.let { index to it } }
            .minByOrNull { it.second }?.takeIf { it.second <= reach }?.first
    }

    private fun fit(floor: PlanFloor, piece: OpeningPiece, wall: Int, target: PlanPixel, middle: Double): PlanOpening? {
        val length = wallLength(floor, wall) ?: return null
        val segment = floor.segment(floor.walls[wall])
        val line = segment.line ?: return null
        val wanted = segment.fractionOf(target) * length
        val taken = floor.openings.filter { it.wallIndex == wall }.mapNotNull { FloorPlanMath.openingRange(floor, it) }.sortedBy { it.start }
        val free = (listOf(0.0) + taken.map { it.endInclusive }).zip(taken.map { it.start } + length)
        val (center, width) = free.mapNotNull { (from, to) ->
            val width = minOf(piece.widthMeters, to - from - SPARE).takeIf { it >= minOf(NARROWEST, piece.widthMeters) } ?: return@mapNotNull null
            wanted.coerceIn(from + width / 2, to - width / 2) to width
        }.minByOrNull { (center, width) -> abs(center - wanted) + piece.widthMeters - width } ?: return null
        val side = line.direction.cross(target - line.origin)
        val toTheRight = piece.toTheRight?.takeIf { abs(side) < middle } ?: (side > 0)
        val height = piece.heightMeters.coerceAtMost(floor.wallHeightMeters - piece.sillMeters)
        return PlanOpening(wall, piece.type, center / length, width, piece.sillMeters, height,
            piece.leaf?.let { DoorSwing(toTheRight != piece.leftHanded, toTheRight, it) }).takeIf { FloorPlanMath.canAddOpening(floor, it) }
    }

    private fun wallLength(floor: PlanFloor, wall: Int) = FloorPlanMath.wallLengthMeters(floor, floor.walls[wall])
}

private const val WIDEST_LEAF = 1.2

/** The hinge goes to the other end of the opening. */
internal fun PlanOpening.hingeSwapped() = copy(swing = swing.orClosed().let { it.copy(hingeAtStart = !it.hingeAtStart) })

/** The leaf opens to the other side of the wall. */
internal fun PlanOpening.sideSwapped() = copy(swing = swing.orClosed().let { it.copy(toTheRight = !it.toTheRight) })

/** A door in place of a window, or the other way around, with the usual heights of what it becomes. */
internal fun PlanOpening.typeSwapped(): PlanOpening {
    val model = (if (type == OpeningType.DOOR) OpeningModel.WINDOW else OpeningModel.LEFT_DOOR).piece
    return copy(type = model.type, sillMeters = model.sillMeters, heightMeters = model.heightMeters,
        swing = if (model.type == OpeningType.WINDOW) null else DoorSwing(hingeAtStart = true, toTheRight = false,
            if (widthMeters > WIDEST_LEAF) DoorLeaf.DOUBLE else DoorLeaf.SINGLE))
}

private fun DoorSwing?.orClosed() = this ?: DoorSwing(hingeAtStart = true, toTheRight = true)
