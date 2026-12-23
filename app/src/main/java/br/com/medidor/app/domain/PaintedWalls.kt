package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Doors and windows of walls that are painted in black or gray: they are exactly where the paint stops. This is the
 * usual way of drawing a plan, and there the drawing itself is more precise than what the network sees in it. The
 * photo was made [zoom] times bigger to get here.
 */
internal class PaintedWalls(private val ink: PlanRaster, private val thickness: Double, private val zoom: Double = 1.0) {
    private companion object {
        /** Darkness from which paint is not only a shadow or a texture. */
        const val MIN_PAINT = 60
        const val MIN_SOLIDITY = .7
        /** Compared to the usual paint of the plan: this much is wall, and less than the second one is an opening. */
        const val WALL = .7
        const val GAP = .45
        /** Share of a wall that has to be painted for this rule to be used. */
        const val PAINTED = .12
        /** In thicknesses of a wall. */
        const val MIN_GAP = 2.5
        /** Enough where the network sees an opening too. */
        const val MIN_SEEN_GAP = 1.3
        const val MIN_WALL = .5
        /** The paint has to go on at least this much for a wall to be made longer. */
        const val FURTHER = 1.5
        /** Between two walls that are the same one. */
        const val SAME_LINE = .6
        /** How far after the end of a wall the paint can start again, with an opening between them. */
        const val REACH = 5.0
        /** How far the paint can be from where the network saw the middle of the wall, and how much of its middle is looked at. */
        const val ASIDE = .5
        const val CORE = .2
        const val JOG = .35
        /** Share of a gap that a line has to cover, to be the glass of a window or one leaf of a sliding door. */
        const val WHOLE_LINE = .85
        const val PART_LINE = .3
        const val LINE_INK = 24
        /** With an arc, to know how wide the doors of this plan are. */
        const val MIN_DOORS = 3
        /** How many pixels wider a thin line gets each time that the photo grows by its own size. */
        const val BLUR = 1.5
    }

    private val arcs = DoorArc(ink)

    /** Null when the walls of this plan are not painted. */
    fun correct(reading: PlanReading): PlanReading? {
        val paint = reading.walls.flatMap { wall ->
            val line = aligned(wall)
            (0 until line.vector.length.toInt()).map { filled(line, it.toDouble()) }
        }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size * 3 / 4] }
        if (paint < MIN_PAINT || solidity(reading) < MIN_SOLIDITY) return null
        val seen = reading.openings.map { found -> reading.walls[found.wall].let { wall ->
            val direction = wall.vector.unit() ?: PlanPixel(1.0, 0.0)
            PixelSegment(wall.start + direction * found.start, wall.start + direction * found.end) to found
        } }
        val walls = mutableListOf<PixelSegment>()
        val openings = mutableListOf<FoundOpening>()
        val whole = joined(reading.walls.map { followed(it, paint) })
        for (wall in whole) {
            val direction = wall.vector.unit() ?: continue
            val own = seen.filter { (place, _) -> wall.distanceTo(place.at(.5)) < thickness && abs(place.vector.dot(direction)) > place.vector.length * .9 }
                .map { (place, found) ->
                    val ends = listOf((place.start - wall.start).dot(direction), (place.end - wall.start).dot(direction)).sorted()
                    found.copy(start = ends[0].coerceAtLeast(0.0), end = ends[1].coerceAtMost(wall.vector.length))
                }
            for (piece in pieces(wall, own, paint, whole - wall) ?: listOf(Piece(wall, own))) {
                openings += piece.openings.map { it.copy(wall = walls.size) }
                walls += piece.wall
            }
        }
        return if (walls.isEmpty()) null else PlanReading(walls, openings + overPaint(walls, openings), reading.thickness)
    }

    /**
     * Doors whose wall was painted without a gap for them: the leaf leaves the wall at a right angle and its arc comes
     * back to it. They are about as wide as the other doors of the plan, or nobody could tell them from a round table.
     */
    private fun overPaint(walls: List<PixelSegment>, openings: List<FoundOpening>): List<FoundOpening> {
        val usual = openings.filter { it.swing?.leaf == DoorLeaf.SINGLE }.mapNotNull { it.leaf }.sorted()
        if (usual.size < MIN_DOORS) return emptyList()
        val width = usual[usual.size / 2]
        val hinges = openings.flatMap { found -> walls[found.wall].let { wall ->
            val direction = wall.vector.unit() ?: return@let emptyList()
            listOf(wall.start + direction * found.start, wall.start + direction * found.end)
        } }
        val result = mutableListOf<FoundOpening>()
        for ((index, wall) in walls.withIndex()) {
            val direction = wall.vector.unit() ?: continue
            val length = wall.vector.length
            val line = aligned(wall)
            for (place in 0..length.toInt()) for (toTheRight in listOf(true, false)) for (way in listOf(1, -1)) {
                val hinge = line.start + direction * place.toDouble()
                val aside = direction.normal() * if (toTheRight) 1.0 else -1.0
                val size = leaf(hinge, aside, width) ?: continue
                val ends = listOf(place.toDouble(), place + way * size).sorted()
                if (ends[0] < -thickness || ends[1] > length + thickness) continue
                // The arc of a door of the wall that arrives here looks the same from this one.
                if (hinges.any { (it - hinge).length < thickness * 2 }) continue
                if ((openings + result).any { it.wall == index && it.start < ends[1] && it.end > ends[0] }) continue
                val arc = arcs.findOver(hinge, hinge + direction * (way * size), toTheRight == (way > 0), thickness) ?: continue
                result += FoundOpening(index, ends[0].coerceAtLeast(0.0), ends[1].coerceAtMost(length), OpeningType.DOOR,
                    DoorSwing(way > 0, toTheRight), arc.leaf)
            }
        }
        return result
    }

    /** How long the line is that leaves the wall at [hinge], when it is like the leaf of a door [width] wide. */
    private fun leaf(hinge: PlanPixel, aside: PlanPixel, width: Double): Double? {
        var end = thickness.toInt()
        while (end < width * 1.5 && (hinge + aside * end.toDouble()).let { ink[it.x.roundToInt(), it.y.roundToInt()] } >= LINE_INK) end++
        return end.toDouble().takeIf { it > width * .75 && it < width * 1.25 }
    }

    /** The whole of a wall that was only partly seen: it goes on while there is paint. */
    private fun followed(wall: PixelSegment, paint: Double): PixelSegment {
        val direction = wall.vector.unit() ?: return wall
        val line = aligned(wall)
        val length = wall.vector.length
        fun further(from: Double, way: Int): Double {
            // From a little inside, because the end may already be on the white of the outer side.
            var place = from - way * thickness
            while (filled(line, place, direction) >= paint * WALL) place += way
            return if ((place - from) * way > thickness * FURTHER) place - way * thickness / 2 else from
        }
        val start = further(0.0, -1)
        val end = further(length, 1)
        return PixelSegment(wall.start + direction * start, wall.start + direction * end)
    }

    /** Pieces of the same wall that now overlap, as one. */
    private fun joined(walls: List<PixelSegment>): List<PixelSegment> {
        val result = mutableListOf<PixelSegment>()
        for (wall in walls.sortedByDescending { it.vector.length }) {
            val index = result.indexOfFirst { other ->
                val direction = other.vector.unit() ?: return@indexOfFirst false
                val ends = listOf(wall.start, wall.end).map { it - other.start }
                val places = ends.map { it.dot(direction) }
                val shared = minOf(places.max(), other.vector.length) - maxOf(places.min(), 0.0)
                // Two walls that only touch can be out of line, and then a single one would miss the paint of both.
                val aside = thickness * if (shared > thickness) SAME_LINE else CORE
                abs(wall.vector.dot(direction)) > wall.vector.length * .995 && ends.all { abs(direction.cross(it)) < aside } && shared > -1
            }
            if (index < 0) { result += wall; continue }
            val other = result[index]
            val direction = other.vector.unit()!!
            val places = listOf(wall.start, wall.end).map { (it - other.start).dot(direction) }
            result[index] = PixelSegment(other.start + direction * minOf(0.0, places.min()), other.start + direction * maxOf(other.vector.length, places.max()))
        }
        return result
    }

    /** 1 when the walls are as dark in the middle as on their faces, and almost 0 when only the faces are drawn. */
    private fun solidity(reading: PlanReading): Double {
        val side = (thickness * .7).roundToInt()
        val core = (thickness * CORE).roundToInt().coerceAtLeast(1)
        return reading.walls.flatMap { wall ->
            val line = aligned(wall)
            val direction = line.vector.unit() ?: return@flatMap emptyList()
            (0..line.vector.length.toInt() step 2).mapNotNull { place ->
                val across = (-side..side).map { step -> (line.start + direction * place.toDouble() + direction.normal() * step.toDouble()).let { ink[it.x.roundToInt(), it.y.roundToInt()] } }
                val face = across.max()
                if (face < MIN_PAINT) null else across.subList(side - core, side + core + 1).min() / face.toDouble()
            }
        }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
    }

    private class Piece(val wall: PixelSegment, val openings: List<FoundOpening>)

    /** Null when [wall] is not painted. In two or more pieces when there is a way through it without any door. */
    private fun pieces(wall: PixelSegment, seen: List<FoundOpening>, paint: Double, others: List<PixelSegment>): List<Piece>? {
        val direction = wall.vector.unit() ?: return null
        val length = wall.vector.length
        val line = aligned(wall)
        val reach = thickness * REACH
        val from = (-reach).toInt()
        // Two walls a little out of line were seen as one, so the paint of each is looked for beside the line of both.
        val jog = (thickness * JOG).roundToInt()
        val beside = (-jog..jog).map { step -> (direction.normal() * step.toDouble()).let { PixelSegment(line.start + it, line.end + it) } }
        val fill = (from..(length + reach).toInt()).map { place -> beside.maxOf { filled(it, place.toDouble(), direction) } / paint }
        val inside = fill.subList(-from, (-from + length.toInt() + 1).coerceAtMost(fill.size))
        if (inside.count { it >= WALL } < inside.size * PAINTED) return null
        val runs = runs(fill).map { (start, end) -> start + from..end + from }.filter { run ->
            // Where the leaves of a sliding door meet, unless another wall arrives there.
            run.last - run.first >= thickness || run.first < thickness || run.last > length - thickness ||
                others.any { it.distanceTo(wall.start + direction * ((run.first + run.last) / 2.0)) <= thickness }
        }
        if (runs.isEmpty()) return null
        // The wall goes from paint to paint: a little further when it ended in an opening, or back when nothing follows.
        val seenFirst = runs.indexOfFirst { it.last >= 0 }
        val seenLast = runs.indexOfLast { it.first <= length }
        if (seenFirst < 0 || seenLast < 0) return null
        val opensAtStart = seenFirst > 0 && runs[seenFirst].first > thickness && -runs[seenFirst - 1].last <= reach
        val opensAtEnd = seenLast < runs.lastIndex && runs[seenLast].last < length - thickness && runs[seenLast + 1].first - length <= reach
        val first = if (opensAtStart) seenFirst - 1 else seenFirst
        val last = if (opensAtEnd) seenLast + 1 else seenLast
        if (last < first) return null
        val start = when {
            runs[first].last < 0 -> runs[first].last - thickness / 2
            runs[first].first > thickness -> runs[first].first.toDouble()
            else -> 0.0
        }
        val stop = when {
            runs[last].first > length -> runs[last].first + thickness / 2
            runs[last].last < length - thickness -> runs[last].last.toDouble()
            else -> length
        }
        val result = mutableListOf<Piece>()
        var begin = start
        var openings = mutableListOf<FoundOpening>()
        fun close(place: Double) {
            if (place - begin >= thickness) result += Piece(PixelSegment(wall.start + direction * begin, wall.start + direction * place), openings)
        }
        for (index in first until last) {
            val gap = runs[index].last + 1.0..runs[index + 1].first.toDouble()
            val width = gap.endInclusive - gap.start
            val inIt = seen.filter { minOf(it.end, gap.endInclusive) - maxOf(it.start, gap.start) > width / 3 }
            if (width < thickness * if (inIt.isEmpty()) MIN_GAP else MIN_SEEN_GAP) continue
            val found = opening(line, direction, gap, inIt)
            if (found != null) openings += found.copy(start = gap.start - begin, end = gap.endInclusive - begin)
            else {
                close(gap.start)
                begin = gap.endInclusive
                openings = mutableListOf()
            }
        }
        close(stop)
        return result
    }

    /** Painted stretches, without the thin lines that only cross an opening. */
    private fun runs(fill: List<Double>): List<Pair<Int, Int>> {
        val runs = mutableListOf<Pair<Int, Int>>()
        var start = -1
        for (place in 0..fill.size) {
            val painted = place < fill.size && fill[place] >= if (start < 0) WALL else GAP
            if (painted && start < 0) start = place
            if (!painted && start >= 0) {
                if (place - start >= thickness * MIN_WALL) {
                    val before = runs.lastOrNull()
                    if (before != null && start - before.second < thickness * MIN_WALL) runs[runs.lastIndex] = before.first to place - 1
                    else runs += start to place - 1
                }
                start = -1
            }
        }
        return runs
    }

    private fun opening(line: PixelSegment, direction: PlanPixel, gap: ClosedFloatingPointRange<Double>, seen: List<FoundOpening>): FoundOpening? {
        val arc = arcs.find(line.start + direction * gap.start, line.start + direction * gap.endInclusive, thickness)
        if (arc != null) return FoundOpening(0, gap.start, gap.endInclusive, OpeningType.DOOR, arc.swing, arc.leaf)
        val lines = (-(thickness * .7).roundToInt()..(thickness * .7).roundToInt()).map { step -> covered(line, direction, gap, step) }
        val opinion = seen.groupBy { it.type }.maxByOrNull { (_, same) -> same.sumOf { it.width } }?.key
        val whole = lines.indices.count { lines[it] >= WHOLE_LINE && (it == 0 || lines[it - 1] < WHOLE_LINE) }
        val type = when {
            whole == 2 && opinion == OpeningType.DOOR -> OpeningType.DOOR
            whole >= 2 || lines.count { it >= WHOLE_LINE } - BLUR * (zoom - 1) > thickness / 2 -> OpeningType.WINDOW
            // The leaves of a sliding door.
            lines.any { it >= PART_LINE && it < WHOLE_LINE } -> OpeningType.DOOR
            // Nothing, or one line from side to side, which is only the edge of the floor.
            else -> opinion ?: return null
        }
        return FoundOpening(0, gap.start, gap.endInclusive, type)
    }

    /** The share of [gap] where something is drawn, [step] pixels to the side of the middle of the wall. */
    private fun covered(line: PixelSegment, direction: PlanPixel, gap: ClosedFloatingPointRange<Double>, step: Int): Double {
        val aside = direction.normal() * step.toDouble()
        val places = (gap.start.toInt() + 2..gap.endInclusive.toInt() - 2).toList()
        return places.count { place -> (line.start + direction * place.toDouble() + aside).let { ink[it.x.roundToInt(), it.y.roundToInt()] } >= LINE_INK } /
            places.size.coerceAtLeast(1).toDouble()
    }

    /** [wall] moved a little to the side, to the middle of its paint. */
    private fun aligned(wall: PixelSegment): PixelSegment {
        val side = wall.vector.unit()?.normal() ?: return wall
        val limit = (thickness * ASIDE).roundToInt()
        val step = (-limit..limit).sortedBy { abs(it) }.maxBy { step ->
            val moved = PixelSegment(wall.start + side * step.toDouble(), wall.end + side * step.toDouble())
            (0..wall.vector.length.toInt() step 3).sumOf { filled(moved, it.toDouble()) }
        }
        return PixelSegment(wall.start + side * step.toDouble(), wall.end + side * step.toDouble())
    }

    /** How dark the middle of the wall is, [place] pixels from where it starts. */
    private fun filled(wall: PixelSegment, place: Double, direction: PlanPixel = wall.vector.unit() ?: PlanPixel(1.0, 0.0)): Double {
        val side = direction.normal()
        val reach = (thickness * CORE).roundToInt().coerceAtLeast(1)
        // The lightest place: the glass of a window is also dark, but only a line with white on its sides.
        return (-reach..reach).minOf { step ->
            (wall.start + direction * place + side * step.toDouble()).let { ink[it.x.roundToInt(), it.y.roundToInt()] }
        }.toDouble()
    }
}
