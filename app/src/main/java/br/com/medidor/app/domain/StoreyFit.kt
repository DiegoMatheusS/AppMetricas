package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt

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

/** The rectangle around all the walls of a floor, in meters, along its walls: from one outer corner of the building to the other. */
internal data class FloorRectangle(val width: Double, val depth: Double) {
    val areaM2: Double get() = width * depth
}

/**
 * Puts a floor over the one below it: the outer corners of its rectangle go on the ones of the floor below, as if columns
 * went up from them. Nothing has to be marked for that. Only when nearly all the walls of both floors are the same do
 * the walls decide, because then a porch on just one of them would change its rectangle. The upper floor of many houses is
 * another building, smaller or with balconies: when the stairs are known on both plans, they go one over the other whatever
 * the outer walls do. A front marked on both plans tells how one is turned to the other.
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
    /** Two sizes that were given and differ less than this are the same one, measured twice. */
    private const val SAME_MEASURE = 1.1
    /** Share of a side of the rectangle below that a floor has to take to have the same side. */
    private const val SAME_SIDE = .95
    /** A plan drawn sideways: how badly its rectangle fits as it is, and how well after a quarter of a turn. */
    private const val SIDEWAYS = .75
    /** In meters: how far apart the stairs of two floors can be and still be the same ones. */
    const val SAME_STAIR = .3
    /** What stairs of the same width are worth, compared to having all the walls on walls. */
    private const val STAIR = 1.0
    /** How much better a turn has to be than two plans drawn to the same side. */
    private const val TURNED = .3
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

    /** Null only when one of the two floors has no walls. With [exactFront] a front that was marked is never moved to another side. */
    fun fit(floors: List<PlanFloor>, index: Int, exactFront: Boolean = false): Result? {
        val given = floors.getOrNull(index)?.takeIf { !it.scaleEstimated } ?: return placed(floors, index, exactFront)
        val result = placed(floors, index, exactFront) ?: return null
        val ratio = given.knownMeters / result.floors[index].knownMeters
        // A size that was only guessed does not replace one that someone gave: the whole building changes instead.
        if (ratio == 1.0 || !floors.take(index).all { it.scaleEstimated }) return result
        return Result(result.floors.mapIndexed { at, floor -> if (at > index) floor else scaled(floor, ratio).copy(scaleEstimated = false) },
            result.sure, result.turned)
    }

    /** Everything about [floor] [ratio] times bigger, with the place it has. */
    private fun scaled(floor: PlanFloor, ratio: Double) =
        PlanSize.resized(floor, ratio).copy(offsetXMeters = floor.offsetXMeters * ratio, offsetYMeters = floor.offsetYMeters * ratio)

    private fun placed(floors: List<PlanFloor>, index: Int, exactFront: Boolean): Result? {
        val base = floors.getOrNull(index - 1) ?: return null
        val upper = floors.getOrNull(index) ?: return null
        if (base.front == null || upper.front == null) return samePlan(floors, index) ?: unmarked(floors, index)
        val first = index == 1
        fun same(side: PlanSide, onlyWhole: Boolean) = turned(base, upper.copy(front = side))
            ?.let { sizes(base, it, first, onlyWhole) }.orEmpty().mapNotNull(::place).filter { it.samePlan }
        val best = same(upper.front, onlyWhole = false).maxByOrNull { it.score }
            ?: (if (exactFront) null else PlanSide.entries.filter { it != upper.front }
                .flatMap { same(it, onlyWhole = true) }.maxByOrNull { it.covered })
            ?: return seat(floors, index)?.result
        return Result(floors.toMutableList().apply { set(index - 1, best.below); set(index, best.above) }, best.sure, best.above.front != upper.front)
    }

    /** [sides]: how alike the two rectangles are in shape, up to 1. [inside]: the floor above does not go out of the one below. */
    private class Seat(val result: Result, val sides: Double, val inside: Boolean, val score: Double,
                       val stairs: Boolean = false)

    private fun seat(floors: List<PlanFloor>, index: Int) = overStairs(floors, index) ?: rectangle(floors, index)

    /** The rectangle of the floor [index] on the one of the floor below. The fronts of both have to be known. */
    private fun rectangle(floors: List<PlanFloor>, index: Int): Seat? {
        val base = floors[index - 1]
        val upper = turned(base, floors[index]) ?: return null
        val fixed = Outline.of(base) ?: return null
        val moving = Outline.of(upper, fixed.axis) ?: return null
        val across = fixed.size.x / moving.size.x
        val down = fixed.size.y / moving.size.y
        val whole = minOf(across, down)
        val lower = floors.take(index)
        val placed = when {
            upper.scaleEstimated || whole in 1 / SAME_MEASURE..SAME_MEASURE -> lower + PlanSize.resized(upper, whole)
            // Everything under it was only a guess, so the building gets the size that is known.
            lower.all { it.scaleEstimated } -> lower.map { scaled(it, 1 / whole) } + upper
            // A measure that someone gave stays, and the floor takes the part of the rectangle that it has.
            else -> lower + upper
        }
        val place = place(Sizes(placed[index - 1], placed[index], 0.0), onRectangle = true) ?: return null
        val alike = whole / maxOf(across, down)
        return Seat(Result(placed.take(index - 1) + place.below + place.above + floors.drop(index + 1), place.sure || place.sameCorners),
            alike, whole >= 1 / SAME_MEASURE, place.score)
    }

    /**
     * The rectangle when no front tells how the plans are turned. Plans of one building are drawn to the same side, unless
     * the rectangle only fits with one of them sideways.
     */
    private fun unmarked(floors: List<PlanFloor>, index: Int): Result? {
        fun seat(turn: Int): Seat? {
            val known = floors[index - 1].front ?: PlanSide.BOTTOM
            return seat(floors.toMutableList().apply {
                set(index - 1, floors[index - 1].copy(front = known))
                set(index, floors[index].copy(front = PlanSide.entries[(known.ordinal + turn) % PlanSide.entries.size]))
            }, index)
        }
        val straight = seat(0) ?: return null
        // Stairs that meet the ones below with the walls on walls tell which side is which.
        if (straight.stairs) {
            val best = listOfNotNull(straight, seat(1), seat(2), seat(3)).maxBy { it.score - if (it === straight) 0.0 else TURNED }
            return unmarked(best, floors)
        }
        val fits = straight.sides >= SIDEWAYS || straight.inside && !floors[index].scaleEstimated
        val best = (if (fits) null else listOfNotNull(seat(1), seat(3)).filter { it.sides >= SAME_SIDE }.maxByOrNull { it.score }) ?: straight
        return unmarked(best, floors)
    }

    private fun unmarked(seat: Seat, floors: List<PlanFloor>) =
        Result(seat.result.floors.mapIndexed { at, floor -> floor.copy(front = floors[at].front) }, seat.result.sure)

    /**
     * The stairs of the floor [index] on the ones of the floor below, or null when they are not known on both. The fronts
     * of both have to be known. A size that was estimated becomes the one that puts the most on the floor below.
     */
    private fun overStairs(floors: List<PlanFloor>, index: Int): Seat? {
        val below = floors[index - 1]
        val upper = turned(below, floors[index]) ?: return null
        if (below.stair == null || upper.stair == null) return null
        val fixed = Outline.of(below) ?: return null
        val guess = Outline.of(upper, fixed.axis) ?: return null
        val whole = minOf(fixed.size.x / guess.size.x, fixed.size.y / guess.size.y)
        val lower = floors.take(index)
        val ratios = when {
            // A size that was given stays, even if it is only that of a floor that was guessed below it.
            !upper.scaleEstimated && !lower.all { it.scaleEstimated } -> listOf(1.0)
            else -> changes(fixed, guess, SIZES.start * minOf(1.0, whole)..SIZES.endInclusive * maxOf(1.0, whole)) + whole + 1.0 +
                listOfNotNull(fixed.stair?.let { below -> guess.stair?.let { width(below) / width(it) } })
        }
        val best = ratios.mapNotNull { ratio -> onStairs(fixed, Outline.of(PlanSize.resized(upper, ratio).copy(offsetXMeters = 0.0, offsetYMeters = 0.0),
            fixed.axis) ?: return@mapNotNull null)?.let { ratio to it } }.maxByOrNull { it.second.second } ?: return null
        val (ratio, place) = best
        val offset = fixed.world(place.first)
        val above = PlanSize.resized(upper, ratio).copy(offsetXMeters = offset.x, offsetYMeters = offset.y, movedByHand = false,
            scaleEstimated = upper.scaleEstimated && below.scaleEstimated)
        return Seat(Result(lower + above + floors.drop(index + 1), sure = true), 1.0, inside = true, score = place.second, stairs = true)
    }

    private fun width(stair: PixelSegment) = minOf(stair.vector.x, stair.vector.y)

    /** The shift that puts the stairs of [moving] on the ones of [fixed], and how much of the rest agrees with it. */
    private fun onStairs(fixed: Outline, moving: Outline): Pair<PlanPixel, Double>? {
        val below = fixed.stair ?: return null
        val above = moving.stair ?: return null
        // One floor may show fewer steps than the other: then one of the ends is the same.
        fun choices(low: Double, high: Double, otherLow: Double, otherHigh: Double) =
            listOf((low + high - otherLow - otherHigh) / 2, low - otherLow, high - otherHigh)
        val alike = 1 - abs(ln(width(below) / width(above))).coerceAtMost(1.0)
        val sides = maxOf(abs(1 - moving.size.x / fixed.size.x), abs(1 - moving.size.y / fixed.size.y)) <= 1 - SAME_SIDE
        val middle = fixed.center - moving.center
        // Steps are read with less care than walls, so walls and corners that are close by have the last word.
        fun exact(places: List<Double>, walls: List<Double>, middle: Double) = places.flatMap { place ->
            if (sides && abs(place - middle) <= SAME_STAIR) listOf(middle) else walls.filter { abs(it - place) <= MAGNET } + place
        }.distinct()
        val across = exact(choices(below.start.x, below.end.x, above.start.x, above.end.x), shifts(fixed.upright, moving.upright), middle.x)
        val down = exact(choices(below.start.y, below.end.y, above.start.y, above.end.y), shifts(fixed.level, moving.level), middle.y)
        return across.flatMap { x -> down.map { PlanPixel(x, it) } }.map { shift ->
            shift to fixed.covers(moving, shift) / moving.length + CORNERS * fixed.corners(moving, shift) / moving.corners +
                STAIR * alike + (if (sides) CORNERS else 0.0) - DOUBT * fixed.outside(moving, shift) / (fixed.size.x + fixed.size.y)
        }.maxBy { it.second }
    }

    /** In meters, how far the stairs of [floor] are from the ones [below] where both are now, or null when they are not known. */
    fun stairGap(below: PlanFloor, floor: PlanFloor): Double? {
        val fixed = Outline.of(below) ?: return null
        val from = fixed.stair ?: return null
        val to = Outline.of(floor, fixed.axis)?.stair ?: return null
        fun gap(a: Double, b: Double, c: Double, d: Double) = minOf(abs(a + b - c - d) / 2, abs(a - c), abs(b - d))
        return PlanPixel(gap(from.start.x, from.end.x, to.start.x, to.end.x), gap(from.start.y, from.end.y, to.start.y, to.end.y)).length
    }

    /** The floor [index] a quarter of a turn further over the one below. From then on, the fronts keep it that way. */
    fun quarterTurned(floors: List<PlanFloor>, index: Int): Result? {
        val below = floors.getOrNull(index - 1) ?: return null
        val floor = floors.getOrNull(index) ?: return null
        val sides = PlanSide.entries
        val front = below.front ?: PlanSide.BOTTOM
        val turns = ((floor.rotationDegrees - below.rotationDegrees) / 90).roundToInt()
        val now = floor.front.takeIf { below.front != null } ?: sides[(front.ordinal - turns).mod(sides.size)]
        return fit(floors.toMutableList().apply {
            set(index - 1, below.copy(front = front))
            set(index, floor.copy(front = sides[(now.ordinal - 1).mod(sides.size)]))
        }, index, exactFront = true)
    }

    /** The rectangle around the walls of [floor], or null without walls or scale. */
    fun rectangle(floor: PlanFloor): FloorRectangle? = Outline.of(floor)?.size?.let { FloorRectangle(it.x, it.y) }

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
                .mapNotNull(::place).filter { it.samePlan }.maxByOrNull { it.score } ?: continue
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

    /**
     * Whether the rectangle of [floor] is inside the one [below] and as big as it at least one way. A [part] of it is
     * enough for a floor with a size that was given.
     */
    private fun seated(below: PlanFloor, floor: PlanFloor, part: Boolean = false): Boolean {
        val fixed = Outline.of(below) ?: return false
        val moving = Outline.of(floor, fixed.axis) ?: return false
        return fixed.outside(moving, PlanPixel(0.0, 0.0)) <= SAME_WALL && (part && !floor.scaleEstimated ||
            maxOf(moving.size.x / fixed.size.x, moving.size.y / fixed.size.y) >= SAME_SIDE)
    }

    private fun inPlace(below: PlanFloor, floor: PlanFloor) = joined(below, floor) ||
        stairGap(below, floor)?.let { it <= SAME_STAIR } ?: seated(below, floor, part = true)

    /** The lowest floor that is out of the rectangle below, or null. */
    fun loose(floors: List<PlanFloor>): Int? =
        (1..floors.lastIndex).firstOrNull { !inPlace(floors[it - 1], floors[it]) && fit(floors, it) != null }

    /**
     * [floors] with every one that never got a place over the floor below in it. Floors moved by hand, or with both
     * fronts marked, were already placed and stay unless the one below moves.
     */
    fun settled(floors: List<PlanFloor>): List<PlanFloor> = (1..floors.lastIndex).fold(floors) { placed, index ->
        val below = placed[index - 1]
        val floor = placed[index]
        val chosen = below == floors[index - 1] && (floor.movedByHand || below.front != null && floor.front != null)
        if (chosen || inPlace(below, floor)) placed else fit(placed, index)?.floors ?: placed
    }

    private fun turned(below: PlanFloor, floor: PlanFloor) = turn(below, floor)?.let { floor.copy(rotationDegrees = it) }

    /**
     * Both floors in sizes that they may have. [doubt]: how far those are from what was guessed. [enough]: the share of
     * the walls that proves them.
     */
    private class Sizes(val below: PlanFloor, val above: PlanFloor, val doubt: Double,
                        val enough: Double = if (doubt == 0.0) SURE else SURE_OF_SIZE)

    /** [repeated]: how much wall of the floor above stands on the one below, compared to all that the one below has. */
    private class Place(val below: PlanFloor, val above: PlanFloor, val covered: Double, val repeated: Double, val score: Double, val sure: Boolean,
                        val sameCorners: Boolean) {
        val samePlan get() = covered >= SAME_PLAN && repeated >= WHOLE_PLAN
    }

    private fun place(sizes: Sizes) = place(sizes, onRectangle = false)

    /**
     * The best place for the floor above in one of its sizes. With [onRectangle] it does not leave the rectangle below:
     * the walls only choose where it goes along a side that it does not fill.
     */
    private fun place(sizes: Sizes, onRectangle: Boolean): Place? {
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
        val room = fixed.size - moving.size
        fun choices(shifts: List<Double>, start: Double, middle: Double, room: Double) = when {
            !onRectangle -> shifts + start
            // The same side: half of the little that is left over goes to each corner.
            room <= SAME_WALL -> listOf(middle)
            else -> shifts.filter { abs(it - middle) <= room / 2 } + listOf(start, middle - room / 2, middle + room / 2)
        }
        val across = choices(shifts(fixed.upright, moving.upright), start.x, centered.x, room.x)
        val down = choices(shifts(fixed.level, moving.level), start.y, centered.y, room.y)
        fun score(shift: PlanPixel) = fixed.covers(moving, shift) + CORNER * fixed.corners(moving, shift) - OUTSIDE * fixed.outside(moving, shift) -
            AWAY_FROM_FRONT * (aligned - shift).let { if (sideways) abs(it.x) else abs(it.y) }.coerceAtMost(3.0)
        val best = across.flatMap { x -> down.map { PlanPixel(x, it) } }.maxBy(::score)
        val covered = fixed.covers(moving, best) / moving.length
        val sure = covered >= sizes.enough
        val offset = fixed.world(when {
            sure -> best
            onRectangle -> PlanPixel(if (room.x <= SAME_WALL) centered.x else start.x, if (room.y <= SAME_WALL) centered.y else start.y)
            else -> start
        })
        // With this many walls, or all the corners, in the same place, both have the size of the one that is known.
        val sameCorners = onRectangle && maxOf(abs(1 - moving.size.x / fixed.size.x), abs(1 - moving.size.y / fixed.size.y)) <= 1 - SAME_SIDE
        val known = (covered >= SURE_OF_SIZE || sameCorners) && !(below.scaleEstimated && above.scaleEstimated)
        return Place(if (known) below.copy(scaleEstimated = false) else below,
            above.copy(offsetXMeters = offset.x, offsetYMeters = offset.y, scaleEstimated = above.scaleEstimated && !known, movedByHand = false),
            // By meter of wall and by corner, or the size alone would make one of them better.
            covered, covered * moving.length / fixed.length, (score(best) - CORNER * fixed.corners(moving, best)) / moving.length +
                CORNERS * fixed.corners(moving, best) / moving.corners - DOUBT * sizes.doubt, sure, sameCorners)
    }

    /** [fit], and then the floors above it, which stand on it. */
    fun stack(floors: List<PlanFloor>, from: Int): Result? {
        val first = fit(floors, from) ?: return null
        return Result((from + 1..floors.lastIndex).fold(first.floors) { placed, index -> fit(placed, index)?.floors ?: placed }, first.sure, first.turned)
    }

    /**
     * [floors] after a measure was given to the floor [index], which is [measured] now. One building has one size, so the
     * floors that stand on its walls or corners, or have them on theirs, grow or shrink with it.
     */
    fun resized(floors: List<PlanFloor>, index: Int, measured: PlanFloor): List<PlanFloor> {
        val before = FloorPlanMath.pixelsPerMeter(floors[index])
        val after = FloorPlanMath.pixelsPerMeter(measured)
        val ratio = if (before == null || after == null) 1.0 else before / after
        if (ratio == 1.0) return floors.mapIndexed { at, floor -> if (at == index) measured else floor }
        fun joined(upper: Int) = joined(floors[upper - 1], floors[upper]) || seated(floors[upper - 1], floors[upper]) ||
            stairGap(floors[upper - 1], floors[upper])?.let { it <= SAME_STAIR } == true
        val lowest = (index downTo 1).firstOrNull { !joined(it) } ?: 0
        val highest = (index + 1..floors.lastIndex).firstOrNull { !joined(it) }?.minus(1) ?: floors.lastIndex
        return floors.mapIndexed { at, floor -> when {
            at == index -> measured.copy(offsetXMeters = floor.offsetXMeters * ratio, offsetYMeters = floor.offsetYMeters * ratio)
            at in lowest..highest -> scaled(floor, ratio).copy(scaleEstimated = measured.scaleEstimated)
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
     * walls of the one below, and the distances between those tell its real size. The last one gives both floors the same
     * rectangle. With [onlyWhole] just that one is tried.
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
    private class Outline private constructor(val axis: Double, walls: List<PixelSegment>, stair: List<PlanPixel>?) {
        /** From its corner with the lowest coordinates to the opposite one. */
        val stair = stair?.let { (a, b) -> PixelSegment(PlanPixel(minOf(a.x, b.x), minOf(a.y, b.y)), PlanPixel(maxOf(a.x, b.x), maxOf(a.y, b.y))) }
            ?.takeIf { it.vector.x > 0 && it.vector.y > 0 }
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
                fun straight(point: PlanPoint): PlanPixel? {
                    val (x, y) = PlanFloorPose.worldMeters(floor, point) ?: return null
                    return PlanFloorPose.rotate(x, y, -axis).let { PlanPixel(it.first, it.second) }
                }
                val walls = floor.walls.map { PixelSegment(straight(it.start) ?: return null, straight(it.end) ?: return null) }
                val stair = floor.stair?.let { listOf(straight(it.from) ?: return null, straight(it.to) ?: return null) }
                return Outline(axis, walls, stair).takeIf { it.size.x > 0 && it.size.y > 0 }
            }
        }
    }
}
