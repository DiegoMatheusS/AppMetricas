package br.com.medidor.app.domain

import kotlin.math.abs

enum class WallEnd {
    START, END;

    val other: WallEnd get() = if (this == START) END else START
}

fun PlanWall.at(end: WallEnd): PlanPoint = if (end == WallEnd.START) start else this.end

enum class WallRefusal(val message: String) {
    NO_SCALE("Marque a escala da planta antes de editar as paredes."),
    TOO_SHORT("A parede ficaria curta demais."),
    DUPLICATED("Já existe uma parede nesse lugar."),
    OUTSIDE_PLAN("A parede sairia da imagem da planta."),
    OPENING_DOES_NOT_FIT("Uma porta ou janela não caberia nessa parede. Diminua ou remova a abertura antes."),
    TOO_MANY("Este andar já chegou ao limite de ${WallEditing.MAX_WALLS} paredes.")
}

sealed interface WallEdit {
    data class Done(val floor: PlanFloor) : WallEdit
    data class Refused(val reason: WallRefusal) : WallEdit
}

/**
 * Edits that keep a floor consistent: walls that share a corner stay joined, a wall that ends on another
 * stays touching it, and openings keep their place. An edit that cannot keep them is refused, never partial.
 */
object WallEditing {
    const val MAX_WALLS = 300
    private const val MIN_METERS = .05

    /** Sine of about eight degrees: below it two walls run in the same direction. */
    private const val PARALLEL = .14

    fun add(floor: PlanFloor, wall: PlanWall): WallEdit {
        val length = FloorPlanMath.wallLengthMeters(floor, wall) ?: return WallEdit.Refused(WallRefusal.NO_SCALE)
        return when {
            length < MIN_METERS -> WallEdit.Refused(WallRefusal.TOO_SHORT)
            floor.walls.size >= MAX_WALLS -> WallEdit.Refused(WallRefusal.TOO_MANY)
            floor.walls.any { overlaps(floor, it, wall) } -> WallEdit.Refused(WallRefusal.DUPLICATED)
            else -> WallEdit.Done(floor.copy(walls = floor.walls + wall))
        }
    }

    /** Openings refer to walls by position, so the ones after the removed wall are renumbered. */
    fun remove(floor: PlanFloor, index: Int): PlanFloor {
        if (index !in floor.walls.indices) return floor
        return floor.copy(
            walls = floor.walls.filterIndexed { i, _ -> i != index },
            openings = floor.openings.filter { it.wallIndex != index }
                .map { if (it.wallIndex > index) it.copy(wallIndex = it.wallIndex - 1) else it }
        )
    }

    /** Closest wall to a touch; [tolerance] is in image pixels. */
    fun wallAt(floor: PlanFloor, point: PlanPoint, tolerance: Double): Int? {
        val target = floor.pixel(point)
        return floor.walls.indices.minByOrNull { floor.segment(floor.walls[it]).distanceTo(target) }
            ?.takeIf { floor.segment(floor.walls[it]).distanceTo(target) <= tolerance }
    }

    /** How far along a wall a touch is, from 0 at the start to 1 at the end, and the length of the wall in meters. */
    fun positionOn(floor: PlanFloor, index: Int, point: PlanPoint): Pair<Double, Double>? {
        val length = FloorPlanMath.wallLengthMeters(floor, floor.walls[index]) ?: return null
        return floor.segment(floor.walls[index]).fractionOf(floor.pixel(point)) to length
    }

    /** Walls that meet at one end of a wall, including that wall. */
    fun joinedAt(floor: PlanFloor, index: Int, end: WallEnd): Map<Int, WallEnd> {
        val corner = floor.pixel(floor.walls[index].at(end))
        val reach = floor.joinReach
        val joined = mutableMapOf(index to end)
        floor.walls.forEachIndexed { i, wall ->
            if (i == index) return@forEachIndexed
            WallEnd.entries.minBy { floor.pixel(wall.at(it)).distanceTo(corner) }
                .takeIf { floor.pixel(wall.at(it)).distanceTo(corner) <= reach }
                ?.let { joined[i] = it }
        }
        return joined
    }

    /** Snaps a dragged corner to straight continuations of every wall that meets there. */
    fun snapCorner(floor: PlanFloor, index: Int, end: WallEnd, touch: PlanPoint, tolerance: Double): SnappedPoint {
        val joined = joinedAt(floor, index, end)
        return WallSnapping.snap(
            floor, touch, tolerance,
            anchors = joined.map { (wall, side) -> floor.walls[wall].at(side.other) }.distinct(),
            ignored = joined.keys
        )
    }

    fun moveCorner(floor: PlanFloor, index: Int, end: WallEnd, to: PlanPoint): WallEdit {
        if (!floor.calibrated) return WallEdit.Refused(WallRefusal.NO_SCALE)
        val walls = floor.walls.toMutableList()
        val joined = joinedAt(floor, index, end)
        joined.forEach { (wall, side) -> walls[wall] = walls[wall].with(side, to) }
        return finish(floor, walls, joined.toEnds())
    }

    /**
     * Gives a wall an exact length, keeping the [fixed] end in place. The walls at the other end move along,
     * and the ones in the same direction stretch, so a rectangular room stays rectangular.
     */
    fun setLength(floor: PlanFloor, index: Int, meters: Double, fixed: WallEnd): WallEdit {
        val scale = FloorPlanMath.pixelsPerMeter(floor) ?: return WallEdit.Refused(WallRefusal.NO_SCALE)
        if (!meters.isFinite() || meters < MIN_METERS) return WallEdit.Refused(WallRefusal.TOO_SHORT)
        val wall = floor.walls[index]
        val anchor = floor.pixel(wall.at(fixed))
        val direction = (floor.pixel(wall.at(fixed.other)) - anchor).unit()
            ?: return WallEdit.Refused(WallRefusal.TOO_SHORT)
        val shift = anchor + direction * (meters * scale) - floor.pixel(wall.at(fixed.other))
        val walls = floor.walls.toMutableList()
        carriedEnds(floor, index, fixed, direction).forEach { (i, end) ->
            val moved = floor.pointAt(floor.pixel(floor.walls[i].at(end)) + shift)
                ?: return WallEdit.Refused(WallRefusal.OUTSIDE_PLAN)
            walls[i] = walls[i].with(end, moved)
        }
        return finish(floor, walls, WallEnd.entries.flatMap { joinedAt(floor, index, it).toEnds() }.toSet())
    }

    /** Wall ends that follow the free end of the resized wall. */
    private fun carriedEnds(
        floor: PlanFloor, index: Int, fixed: WallEnd, direction: PlanPixel
    ): Set<Pair<Int, WallEnd>> {
        val corner = joinedAt(floor, index, fixed.other).toEnds()
        val still = joinedAt(floor, index, fixed).toEnds()
        val anchor = floor.pixel(floor.walls[index].at(fixed))
        val carried = corner.toMutableSet()
        val queue = ArrayDeque(corner.filter { it.first != index })
        while (queue.isNotEmpty()) {
            val (i, end) = queue.removeFirst()
            val segment = floor.segment(floor.walls[i])
            val vector = segment.vector.unit() ?: continue
            if (abs(vector.cross(direction)) < PARALLEL) continue
            val far = joinedAt(floor, i, end.other).toEnds()
            // The walls loop back to the fixed end, as in a triangle: only the corner itself can move.
            if (far.any { it in still } || segment.distanceTo(anchor) <= floor.joinReach) return corner
            far.filter(carried::add).forEach { if (it.first != i) queue += it }
        }
        return carried
    }

    private fun Map<Int, WallEnd>.toEnds() = map { (wall, end) -> wall to end }.toSet()

    /** [placed] are the ends whose position the edit decided; nothing else may move them. */
    private fun finish(before: PlanFloor, moved: List<PlanWall>, placed: Set<Pair<Int, WallEnd>>): WallEdit {
        val walls = keepTouching(before, moved, placed)
        val changed = walls.indices.filter { walls[it] != before.walls[it] }
        val after = before.copy(walls = walls)
        if (changed.any { (FloorPlanMath.wallLengthMeters(after, walls[it]) ?: 0.0) < MIN_METERS })
            return WallEdit.Refused(WallRefusal.TOO_SHORT)
        if (changed.any { i -> walls.indices.any { it != i && overlaps(after, walls[it], walls[i]) &&
                !overlaps(before, before.walls[it], before.walls[i]) } })
            return WallEdit.Refused(WallRefusal.DUPLICATED)
        return carryOpenings(before, after, changed.toSet())
            ?.let { WallEdit.Done(it) } ?: WallEdit.Refused(WallRefusal.OPENING_DOES_NOT_FIT)
    }

    /** A wall that ended in the middle of another is extended or trimmed to where they now meet. */
    private fun keepTouching(
        before: PlanFloor, moved: List<PlanWall>, placed: Set<Pair<Int, WallEnd>>
    ): List<PlanWall> {
        val reach = before.joinReach
        val result = moved.toMutableList()
        val changed = moved.indices.filter { moved[it] != before.walls[it] }
        before.walls.forEachIndexed { guest, guestWall ->
            val hosts = if (moved[guest] == guestWall) changed else moved.indices
            WallEnd.entries.filter { (guest to it) !in placed }.forEach { end ->
                val touch = before.pixel(guestWall.at(end))
                val host = hosts.firstOrNull { i ->
                    val segment = before.segment(before.walls[i])
                    i != guest && segment.distanceTo(touch) <= reach &&
                        segment.start.distanceTo(touch) > reach && segment.end.distanceTo(touch) > reach
                } ?: return@forEach
                val hostNow = before.segment(moved[host])
                val meeting = before.segment(moved[guest]).line?.let { line -> hostNow.line?.intersection(line) }
                    ?.takeIf { hostNow.distanceTo(it) < 1.0 } ?: return@forEach
                // Recalculating a joint that did not move would only add rounding.
                if (meeting.distanceTo(before.pixel(moved[guest].at(end))) < .05) return@forEach
                before.pointAt(meeting)?.let { result[guest] = result[guest].with(end, it) }
            }
        }
        return result
    }

    /** Null when an opening that was valid would no longer fit or would overlap another. */
    private fun carryOpenings(before: PlanFloor, after: PlanFloor, changed: Set<Int>): PlanFloor? {
        val result = after.copy(openings = after.openings.map { opening ->
            if (opening.wallIndex !in changed || FloorPlanMath.openingRange(before, opening) == null) return@map opening
            val old = before.segment(before.walls[opening.wallIndex])
            val new = after.segment(after.walls[opening.wallIndex])
            val length = FloorPlanMath.wallLengthMeters(after, after.walls[opening.wallIndex]) ?: return null
            if (opening.widthMeters >= length) return null
            // The drawing underneath does not move, so the opening stays over the same spot of the plan.
            val fraction = if (new.vector.distanceTo(old.vector) < 1.0) opening.centerFraction
                else new.fractionOf(old.at(opening.centerFraction))
            val margin = opening.widthMeters / 2 / length
            opening.copy(centerFraction = fraction.coerceIn(margin, 1 - margin))
        })
        for (index in after.openings.indices) {
            val opening = result.openings[index]
            if (opening.wallIndex !in changed ||
                FloorPlanMath.openingRange(before, before.openings[index]) == null) continue
            val others = result.copy(openings = result.openings.filterIndexed { i, _ -> i != index })
            if (!FloorPlanMath.canAddOpening(others, opening)) return null
        }
        return result
    }

    private fun PlanWall.with(end: WallEnd, point: PlanPoint) =
        if (end == WallEnd.START) copy(start = point) else copy(end = point)

    /** True when both walls run over each other, not just when they touch or cross. */
    private fun overlaps(floor: PlanFloor, a: PlanWall, b: PlanWall): Boolean {
        val base = floor.segment(a)
        val other = floor.segment(b)
        val line = base.line ?: return false
        if (line.distanceTo(other.start) > floor.joinReach || line.distanceTo(other.end) > floor.joinReach) return false
        return base.at(base.fractionOf(other.start)).distanceTo(base.at(base.fractionOf(other.end))) > floor.joinReach * 2
    }
}
