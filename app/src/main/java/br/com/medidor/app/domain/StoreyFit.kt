package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln

/** The side of the image of a plan where the front of the building is, [degrees] clockwise from the right side. */
enum class PlanSide(val degrees: Double) {
    RIGHT(0.0), BOTTOM(90.0), LEFT(180.0), TOP(270.0);

    companion object {
        /** The side of the walls of [floor] that is closer to a touch, or null when there are no walls. */
        fun nearest(floor: PlanFloor, touch: PlanPoint): PlanSide? {
            val ends = floor.walls.flatMap { listOf(it.start, it.end) }
            if (ends.isEmpty()) return null
            fun share(values: List<Float>, at: Float) =
                (at - (values.min() + values.max()) / 2) / (values.max() - values.min()).coerceAtLeast(.01f)
            val across = share(ends.map { it.x }, touch.x)
            val down = share(ends.map { it.y }, touch.y)
            return if (abs(across) >= abs(down)) (if (across > 0) RIGHT else LEFT) else if (down > 0) BOTTOM else TOP
        }
    }
}

/**
 * Puts a floor over the one below it. The front of the building, marked on both plans, tells how one is turned to the
 * other; the walls that go on from one floor to the next tell the exact place.
 */
internal object StoreyFit {
    /** In meters: how far two walls can be to still be the same one. */
    private const val SAME_WALL = .15
    /** Share of the walls of a floor that have to stand on the ones below for the place to be certain. */
    private const val SURE = .5
    /** What a meter of building outside of the floor below, or away from its front, costs in meters of wall. */
    private const val OUTSIDE = .5
    private const val AWAY_FROM_FRONT = .3
    /** And what it is worth, in meters of wall, that a wall ends where one of the floor below does. */
    private const val CORNER = 1.0
    private const val PLACES = 14
    /** How much an estimated size may change, how many changes are tried and how close two of them are the same one. */
    private val SIZES = .75..1.35
    private const val CHANGES = 12
    private const val SAME_SIZE = .02
    private const val FAR_APART = 2.0
    /** The more the size can change, the easier it is for walls to meet by chance. */
    private const val SURE_OF_SIZE = .6
    private const val DOUBT = .3
    /** How far a floor moved by hand goes by itself to the walls below. */
    private const val MAGNET = .25

    /** All the [floors] of the project after the fit. Not [sure]: too few walls are the same, someone has to check it. */
    class Result(val floors: List<PlanFloor>, val sure: Boolean)

    /** Null while the front of one of the two floors is not known, or one of them has no walls. */
    fun fit(floors: List<PlanFloor>, index: Int): Result? {
        val base = floors.getOrNull(index - 1) ?: return null
        val upper = floors.getOrNull(index) ?: return null
        val turned = upper.copy(rotationDegrees = turn(base, upper) ?: return null)
        val best = sizes(base, turned, first = index == 1).mapNotNull { (below, above, change) -> place(below, above, change) }
            .maxByOrNull { it.score } ?: return null
        return Result(floors.toMutableList().apply { set(index - 1, best.below); set(index, best.above) }, best.sure)
    }

    private class Place(val below: PlanFloor, val above: PlanFloor, val score: Double, val sure: Boolean)

    /** The best place for the floor [above], whose size changed by [change] to get here. */
    private fun place(below: PlanFloor, above: PlanFloor, change: Double): Place? {
        val fixed = Outline.of(below) ?: return null
        val moving = Outline.of(above.copy(offsetXMeters = 0.0, offsetYMeters = 0.0), fixed.axis) ?: return null
        val front = checkNotNull(below.front).degrees
        // Where the front of both would be the same, side by side: what is left when no wall helps.
        val centered = fixed.center - moving.center
        val aligned = fixed.front(front) - moving.front(front)
        val sideways = front == 0.0 || front == 180.0
        val start = if (sideways) PlanPixel(aligned.x, centered.y) else PlanPixel(centered.x, aligned.y)
        val across = shifts(fixed.upright, moving.upright) + start.x
        val down = shifts(fixed.level, moving.level) + start.y
        fun score(shift: PlanPixel) = fixed.covers(moving, shift) + CORNER * fixed.corners(moving, shift) - OUTSIDE * fixed.outside(moving, shift) -
            AWAY_FROM_FRONT * (aligned - shift).let { if (sideways) abs(it.x) else abs(it.y) }.coerceAtMost(3.0)
        val best = across.flatMap { x -> down.map { PlanPixel(x, it) } }.maxBy(::score)
        val covered = fixed.covers(moving, best) / moving.length
        val sure = covered >= if (change == 1.0) SURE else SURE_OF_SIZE
        val offset = fixed.world(if (sure) best else start)
        // With this many walls in the same place, both have the size of the one that is known.
        val known = covered >= SURE_OF_SIZE && !(below.scaleEstimated && above.scaleEstimated)
        return Place(if (known) below.copy(scaleEstimated = false) else below,
            above.copy(offsetXMeters = offset.x, offsetYMeters = offset.y, scaleEstimated = above.scaleEstimated && !known),
            // By meter of wall, or the bigger size would always win.
            (if (sure) 1.0 else 0.0) + score(best) / moving.length - DOUBT * abs(ln(change)), sure)
    }

    /** [fit], and then the floors above it, which stand on it. */
    fun stack(floors: List<PlanFloor>, from: Int): Result? {
        val first = fit(floors, from) ?: return null
        return Result((from + 1..floors.lastIndex).fold(first.floors) { placed, index -> fit(placed, index)?.floors ?: placed }, first.sure)
    }

    /** [floor] after a small slip to where more of its walls stand on the ones [below]. */
    fun snapped(below: PlanFloor, floor: PlanFloor): PlanFloor {
        val fixed = Outline.of(below) ?: return floor
        val moving = Outline.of(floor, fixed.axis) ?: return floor
        fun near(shifts: List<Double>) = shifts.filter { abs(it) <= MAGNET } + 0.0
        val best = near(shifts(fixed.upright, moving.upright)).flatMap { x -> near(shifts(fixed.level, moving.level)).map { PlanPixel(x, it) } }
            .maxBy { fixed.covers(moving, it) }
        val by = fixed.world(best)
        return floor.copy(offsetXMeters = floor.offsetXMeters + by.x, offsetYMeters = floor.offsetYMeters + by.y)
    }

    /** The turn that brings the front of [floor] to the front of [below], with the walls of a crooked photo made parallel. */
    private fun turn(below: PlanFloor, floor: PlanFloor): Double? {
        val front = (below.front ?: return null).degrees - (floor.front ?: return null).degrees
        return PlanFloorPose.normalizeDegrees(below.rotationDegrees + front + lean(below) - lean(floor))
    }

    private fun lean(floor: PlanFloor) = PlanTilt.degrees(floor.walls.map(floor::segment))

    /**
     * Both floors in the sizes that they may have. One that was only estimated can be a little off: the outer walls of
     * the floor above usually stand on walls of the one below, and the distances between those tell its real size.
     */
    private fun sizes(below: PlanFloor, above: PlanFloor, first: Boolean): List<Triple<PlanFloor, PlanFloor, Double>> {
        val same = listOf(Triple(below, above, 1.0))
        // The floors under this one were already placed with its size.
        if (!above.scaleEstimated && !(below.scaleEstimated && first)) return same
        val fixed = Outline.of(below) ?: return same
        val moving = Outline.of(above, fixed.axis) ?: return same
        return same + changes(fixed, moving).map { ratio ->
            if (above.scaleEstimated) Triple(below, PlanSize.resized(above, ratio), ratio) else Triple(PlanSize.resized(below, 1 / ratio), above, ratio)
        }
    }

    /** Every distance between two walls of one floor could be one between two walls of the other. The most repeated ratios win. */
    private fun changes(fixed: Outline, moving: Outline): List<Double> {
        fun distances(lines: List<Line>) = lines.flatMapIndexed { index, a ->
            lines.drop(index + 1).map { b -> abs(a.offset - b.offset) to minOf(a.length, b.length) }
        }.filter { it.first >= FAR_APART }
        val steps = (ln(SIZES.endInclusive / SIZES.start) / SAME_SIZE).toInt()
        val votes = DoubleArray(steps)
        val sums = DoubleArray(steps)
        for ((below, above) in listOf(fixed.level to moving.level, fixed.upright to moving.upright)) {
            val real = distances(below)
            for ((size, wall) in distances(above)) for ((distance, other) in real) {
                val change = ln(distance / size)
                val step = floor((change - ln(SIZES.start)) / SAME_SIZE).toInt()
                if (step !in votes.indices) continue
                // Far walls tell the size better than near ones.
                val weight = minOf(wall, other) * minOf(size, distance)
                votes[step] += weight
                sums[step] += weight * change
            }
        }
        fun around(values: DoubleArray, step: Int) = (step - 1..step + 1).sumOf { values.getOrElse(it) { 0.0 } }
        return votes.indices.filter { votes[it] > 0 }.sortedByDescending { around(votes, it) }.take(CHANGES)
            .map { exp(sums[it] / votes[it]) }
    }

    /** The shifts that put the most wall of one floor over parallel walls of the other. */
    private fun shifts(fixed: List<Line>, moving: List<Line>): List<Double> {
        val pairs = fixed.flatMap { a -> moving.map { b -> a.offset - b.offset to minOf(a.length, b.length) } }
        fun near(shift: Double) = pairs.filter { abs(it.first - shift) <= SAME_WALL / 2 }
        val found = mutableListOf<Double>()
        for ((shift, _) in pairs.map { (shift, _) -> shift to near(shift).sumOf { it.second } }.sortedByDescending { it.second }) {
            if (found.size == PLACES) break
            if (found.any { abs(it - shift) < SAME_WALL / 2 }) continue
            found += near(shift).let { same -> same.sumOf { it.first * it.second } / same.sumOf { it.second } }
        }
        return found
    }

    private class Line(val offset: Double, val start: Double, val end: Double) { val length get() = end - start }

    /** The walls of a floor in meters, turned by -[axis] degrees so that they go straight across and down. */
    private class Outline private constructor(val axis: Double, walls: List<PixelSegment>) {
        val level = walls.filter { abs(it.vector.y) < abs(it.vector.x) * STRAIGHT }
            .map { Line((it.start.y + it.end.y) / 2, minOf(it.start.x, it.end.x), maxOf(it.start.x, it.end.x)) }
        val upright = walls.filter { abs(it.vector.x) < abs(it.vector.y) * STRAIGHT }
            .map { Line((it.start.x + it.end.x) / 2, minOf(it.start.y, it.end.y), maxOf(it.start.y, it.end.y)) }
        val length = (level + upright).sumOf { it.length }
        private val ends = walls.flatMap { listOf(it.start, it.end) }
        private val low = PlanPixel(ends.minOf { it.x }, ends.minOf { it.y })
        private val high = PlanPixel(ends.maxOf { it.x }, ends.maxOf { it.y })
        val size = high - low
        val center = low + size * .5

        /** A corner of the side of the front, which is [degrees] from the right side of the image. */
        fun front(degrees: Double) = if (degrees < 180) high else low

        /** Meters of the walls of [other], moved by [shift], that stand on the walls of this floor. */
        fun covers(other: Outline, shift: PlanPixel): Double {
            fun covered(fixed: List<Line>, moving: List<Line>, aside: Double, along: Double) = moving.sumOf { line ->
                fixed.filter { abs(it.offset - line.offset - aside) <= SAME_WALL }
                    .sumOf { (minOf(it.end, line.end + along) - maxOf(it.start, line.start + along)).coerceAtLeast(0.0) }.coerceAtMost(line.length)
            }
            return covered(level, other.level, shift.y, shift.x) + covered(upright, other.upright, shift.x, shift.y)
        }

        /** How many ends of the walls of [other], moved by [shift], are at the end of a wall of this floor. */
        fun corners(other: Outline, shift: PlanPixel) = other.ends.count { end -> ends.any { (it - end - shift).length <= SAME_WALL } }

        /** How far [other] goes out of this floor, adding up its four sides. */
        fun outside(other: Outline, shift: PlanPixel): Double {
            val from = low - (other.low + shift)
            val to = other.high + shift - high
            return listOf(from.x, from.y, to.x, to.y).sumOf { it.coerceAtLeast(0.0) }
        }

        fun world(shift: PlanPixel) = PlanFloorPose.rotate(shift.x, shift.y, axis).let { (x, y) -> PlanPixel(x, y) }

        companion object {
            /** Tangent of the angle up to which a wall counts as straight. */
            const val STRAIGHT = .08

            fun of(floor: PlanFloor, axis: Double = floor.rotationDegrees + lean(floor)): Outline? {
                if (floor.walls.isEmpty()) return null
                val walls = floor.walls.map { wall ->
                    val ends = listOf(wall.start, wall.end).map { point ->
                        val (x, y) = PlanFloorPose.worldMeters(floor, point) ?: return null
                        PlanFloorPose.rotate(x, y, -axis).let { PlanPixel(it.first, it.second) }
                    }
                    PixelSegment(ends[0], ends[1])
                }
                return Outline(axis, walls).takeIf { it.size.x > 0 && it.size.y > 0 }
            }
        }
    }
}
