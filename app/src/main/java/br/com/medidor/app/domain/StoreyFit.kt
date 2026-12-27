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
 * other, unless both are the same plan, which needs no mark; the walls that go on from one floor to the next tell the exact place. Without them, the floor takes the whole
 * rectangle of the building.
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
    /** What all the corners together are worth, compared to all the walls. */
    private const val CORNERS = .3
    private const val PLACES = 14
    /** Share that only the same plan has. It is worth more than a front that was marked. */
    private const val SAME_PLAN = .8
    /** And at least how much of the floor below it repeats, or a small room could pass for the whole building. */
    private const val WHOLE_PLAN = .7
    /**
     * How far from both guesses the size may be, how many sizes are tried and how close two of them are the same one. One
     * guess is the size that was estimated, the other one makes both floors as big as each other.
     */
    private val SIZES = .75..1.35
    private const val CHANGES = 12
    private const val SAME_SIZE = .02
    private const val FAR_APART = 2.0
    /** The more the size can change, the easier it is for walls to meet by chance. */
    private const val SURE_OF_SIZE = .6
    private const val DOUBT = .3
    /** How far a floor moved by hand goes by itself to the walls below. */
    private const val MAGNET = .25

    /**
     * All the [floors] of the project after the fit. Not [sure]: too few walls are the same, someone has to check it.
     * [turned]: the walls are the same only with the front on another side, which is now the one of the floor.
     */
    class Result(val floors: List<PlanFloor>, val sure: Boolean, val turned: Boolean = false)

    /**
     * Null when one of the two floors has no walls, or the front of one of them is not known and they are not the same
     * plan. With [exactFront] it is never moved to another side.
     */
    fun fit(floors: List<PlanFloor>, index: Int, exactFront: Boolean = false): Result? {
        val base = floors.getOrNull(index - 1) ?: return null
        val upper = floors.getOrNull(index) ?: return null
        if (base.front == null || upper.front == null) return if (exactFront) null else samePlan(floors, index)
        val first = index == 1
        val marked = sizes(base, turned(base, upper) ?: return null, first).mapNotNull(::place)
        val best = marked.filter { it.sure }.maxByOrNull { it.score }
            ?: (if (exactFront) null else PlanSide.entries.filter { it != upper.front }
                .flatMap { side -> sizes(base, turned(base, upper.copy(front = side))!!, first, onlyWhole = true) }
                .mapNotNull(::place).filter { it.covered >= SAME_PLAN }.maxByOrNull { it.covered })
            ?: marked.lastOrNull() ?: return null
        return Result(floors.toMutableList().apply { set(index - 1, best.below); set(index, best.above) }, best.sure, best.above.front != upper.front)
    }

    /**
     * The fit of two floors with the same plan, which can be told without the front of the building. When only one front
     * is known, the other one follows from it.
     */
    private fun samePlan(floors: List<PlanFloor>, index: Int): Result? {
        val base = floors[index - 1]
        val upper = floors[index]
        val below = base.copy(front = base.front ?: PlanSide.BOTTOM)
        val first = below.front!!.ordinal
        val sides = PlanSide.entries
        // Most plans of one building are drawn to the same side, so that one goes first.
        for (turn in sides.indices) {
            val side = sides[(first + turn) % sides.size]
            val found = sizes(below, turned(below, upper.copy(front = side)) ?: return null, index == 1, onlyWhole = turn > 0)
                .mapNotNull(::place).filter { it.covered >= SAME_PLAN && it.repeated >= WHOLE_PLAN }.maxByOrNull { it.score } ?: continue
            val baseFront = base.front ?: upper.front?.let { sides[(it.ordinal + sides.size - turn) % sides.size] }
            val upperFront = upper.front ?: side.takeIf { base.front != null }
            return Result(floors.toMutableList().apply {
                set(index - 1, found.below.copy(front = baseFront))
                set(index, found.above.copy(front = upperFront))
            }, sure = true)
        }
        return null
    }

    /** Whether the walls of [floor] already stand on the ones [below]. */
    fun joined(below: PlanFloor, floor: PlanFloor): Boolean {
        val fixed = Outline.of(below) ?: return false
        val moving = Outline.of(floor, fixed.axis) ?: return false
        return fixed.covers(moving, PlanPixel(0.0, 0.0)) >= moving.length * SURE
    }

    /** The lowest floor that is away from the walls below although its place on them is certain, or null. */
    fun loose(floors: List<PlanFloor>): Int? =
        (1..floors.lastIndex).firstOrNull { !joined(floors[it - 1], floors[it]) && fit(floors, it)?.sure == true }

    /**
     * [floors] with every one that never got a place over the floor below in it, where the walls leave no doubt. Floors
     * with both fronts marked were already placed, perhaps by hand, and stay unless the one below moves.
     */
    fun settled(floors: List<PlanFloor>): List<PlanFloor> = (1..floors.lastIndex).fold(floors) { placed, index ->
        val below = placed[index - 1]
        val floor = placed[index]
        val chosen = below == floors[index - 1] && below.front != null && floor.front != null
        if (chosen || joined(below, floor)) placed else fit(placed, index)?.takeIf { it.sure }?.floors ?: placed
    }

    /** The floor [index] in the middle of the one below, as big as it: a start until its front is known. */
    fun centered(floors: List<PlanFloor>, index: Int): List<PlanFloor> {
        val below = floors.getOrNull(index - 1)?.copy(front = PlanSide.BOTTOM) ?: return floors
        val upper = floors.getOrNull(index) ?: return floors
        val place = sizes(below, turned(below, upper.copy(front = PlanSide.BOTTOM)) ?: return floors, index == 1).last().let(::place) ?: return floors
        return floors.toMutableList().apply {
            set(index - 1, place.below.copy(front = floors[index - 1].front))
            set(index, place.above.copy(front = upper.front))
        }
    }

    private fun turned(below: PlanFloor, floor: PlanFloor) = turn(below, floor)?.let { floor.copy(rotationDegrees = it) }

    /**
     * Both floors in sizes that they may have. [doubt]: how far those are from what was guessed. [enough]: the share of
     * the walls that proves them.
     */
    private class Sizes(val below: PlanFloor, val above: PlanFloor, val doubt: Double,
                        val enough: Double = if (doubt == 0.0) SURE else SURE_OF_SIZE)

    /** [repeated]: how much wall of the floor above stands on the one below, compared to all that the one below has. */
    private class Place(val below: PlanFloor, val above: PlanFloor, val covered: Double, val repeated: Double, val score: Double, val sure: Boolean)

    /** The best place for the floor above in one of its sizes. */
    private fun place(sizes: Sizes): Place? {
        val below = sizes.below
        val above = sizes.above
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
        val sure = covered >= sizes.enough
        val offset = fixed.world(if (sure) best else start)
        // With this many walls in the same place, both have the size of the one that is known.
        val known = covered >= SURE_OF_SIZE && !(below.scaleEstimated && above.scaleEstimated)
        return Place(if (known) below.copy(scaleEstimated = false) else below,
            above.copy(offsetXMeters = offset.x, offsetYMeters = offset.y, scaleEstimated = above.scaleEstimated && !known),
            // By meter of wall and by corner, or the size alone would make one of them better.
            covered, covered * moving.length / fixed.length, (score(best) - CORNER * fixed.corners(moving, best)) / moving.length +
                CORNERS * fixed.corners(moving, best) / moving.corners - DOUBT * sizes.doubt, sure)
    }

    /** [fit], and then the floors above it, which stand on it. */
    fun stack(floors: List<PlanFloor>, from: Int): Result? {
        val first = fit(floors, from) ?: return null
        return Result((from + 1..floors.lastIndex).fold(first.floors) { placed, index -> fit(placed, index)?.floors ?: placed }, first.sure, first.turned)
    }

    /**
     * [floors] after a measure was given to the floor [index], which is [measured] now. One building has one size, so the
     * floors that stand on its walls, or have them on theirs, grow or shrink with it.
     */
    fun resized(floors: List<PlanFloor>, index: Int, measured: PlanFloor): List<PlanFloor> {
        val before = FloorPlanMath.pixelsPerMeter(floors[index])
        val after = FloorPlanMath.pixelsPerMeter(measured)
        val ratio = if (before == null || after == null) 1.0 else before / after
        if (ratio == 1.0) return floors.mapIndexed { at, floor -> if (at == index) measured else floor }
        fun joined(upper: Int) = joined(floors[upper - 1], floors[upper])
        val lowest = (index downTo 1).firstOrNull { !joined(it) } ?: 0
        val highest = (index + 1..floors.lastIndex).firstOrNull { !joined(it) }?.minus(1) ?: floors.lastIndex
        return floors.mapIndexed { at, floor -> when {
            at == index -> measured.copy(offsetXMeters = floor.offsetXMeters * ratio, offsetYMeters = floor.offsetYMeters * ratio)
            at in lowest..highest -> PlanSize.resized(floor, ratio).copy(offsetXMeters = floor.offsetXMeters * ratio,
                offsetYMeters = floor.offsetYMeters * ratio, scaleEstimated = measured.scaleEstimated)
            else -> floor
        } }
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
     * The sizes to try. One that was only estimated can be far off: the outer walls of the floor above usually stand on
     * walls of the one below, and the distances between those tell its real size. The last one is for when no wall
     * helps: the building has the same rectangle on both floors. With [onlyWhole] just that one is tried.
     */
    private fun sizes(below: PlanFloor, above: PlanFloor, first: Boolean, onlyWhole: Boolean = false): List<Sizes> {
        val same = listOf(Sizes(below, above, 0.0))
        val fixed = Outline.of(below) ?: return same
        val moving = Outline.of(above, fixed.axis) ?: return same
        val whole = minOf(fixed.size.x / moving.size.x, fixed.size.y / moving.size.y)
        // Both sizes were given, or the floors under this one were already placed with theirs: only the same plan changes one.
        if (!above.scaleEstimated && !(below.scaleEstimated && first))
            return listOf(Sizes(below, PlanSize.resized(above, whole), abs(ln(whole)), SAME_PLAN)) + same
        fun resized(ratio: Double) = minOf(abs(ln(ratio)), abs(ln(ratio / whole))).let { doubt ->
            if (above.scaleEstimated) Sizes(below, PlanSize.resized(above, ratio), doubt) else Sizes(PlanSize.resized(below, 1 / ratio), above, doubt)
        }
        if (onlyWhole) return listOf(resized(whole))
        return same + changes(fixed, moving, SIZES.start * minOf(1.0, whole)..SIZES.endInclusive * maxOf(1.0, whole)).map(::resized) + resized(whole)
    }

    /** Every distance between two walls of one floor could be one between two walls of the other. The most repeated ratios win. */
    private fun changes(fixed: Outline, moving: Outline, range: ClosedFloatingPointRange<Double>): List<Double> {
        fun distances(lines: List<Line>) = lines.flatMapIndexed { index, a ->
            lines.drop(index + 1).map { b -> abs(a.offset - b.offset) to minOf(a.length, b.length) }
        }.filter { it.first >= FAR_APART }
        val steps = (ln(range.endInclusive / range.start) / SAME_SIZE).toInt()
        val votes = DoubleArray(steps)
        val sums = DoubleArray(steps)
        for ((below, above) in listOf(fixed.level to moving.level, fixed.upright to moving.upright)) {
            val real = distances(below)
            for ((size, wall) in distances(above)) for ((distance, other) in real) {
                val change = ln(distance / size)
                val step = floor((change - ln(range.start)) / SAME_SIZE).toInt()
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
        val corners = 2 * walls.size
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
