package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Puts separate edges together as they are on the objects: edges that end at the same corner share
 * that point, and lines that cross each other, such as the joints of a tiled floor, are measured
 * from one crossing to the next.
 */
internal object EdgeShape {
    /** Part of a line through [point], from [from] to [to] along the [direction]; seen between [seenFrom] and [seenTo]. */
    class Piece(
        val id: Int, val point: Point3d, val direction: Point3d, val from: Double, val to: Double,
        val openA: Boolean, val openB: Boolean,
        /** The end is on the middle of another edge in the image, which may be in front of this one. */
        val teeA: Boolean, val teeB: Boolean, val seenFrom: Double, val seenTo: Double,
        val error: Double, val firm: Boolean, val away: Double
    ) {
        fun at(place: Double) = plus(point, times(direction, place))
        val length get() = to - from
    }

    /** Pieces of one edge get their own ids: up to this many. */
    const val PIECES = 32
    /** How far apart two edges that touch may seem to be, relative to their distance from the camera. */
    private const val TOUCH = .012
    private const val SMALLEST_TOUCH = .005
    private const val MIN_SINE = .3

    private class Crossing(val first: Double, val second: Double, val gap: Double)

    fun close(pieces: List<Piece>): List<EdgeMap.Edge> {
        val starts = DoubleArray(pieces.size) { pieces[it].from }
        val ends = DoubleArray(pieces.size) { pieces[it].to }
        val cuts = List(pieces.size) { mutableListOf<Double>() }
        val startShift = DoubleArray(pieces.size) { Double.MAX_VALUE }
        val endShift = DoubleArray(pieces.size) { Double.MAX_VALUE }
        fun touches(index: Int, place: Double, reach: Double) {
            val piece = pieces[index]
            val before = abs(place - piece.from)
            val after = abs(place - piece.to)
            if (before <= reach && before < startShift[index] && before <= after) { startShift[index] = before; starts[index] = place }
            else if (after <= reach && after < endShift[index] && after < before) { endShift[index] = after; ends[index] = place }
            else if (place > piece.from + inner(piece, reach) && place < piece.to - inner(piece, reach)) cuts[index] += place
        }
        for (i in pieces.indices) for (j in i + 1 until pieces.size) {
            val a = pieces[i]
            val b = pieces[j]
            val crossing = cross(a, b) ?: continue
            val near = max(SMALLEST_TOUCH, min(a.away, b.away) * TOUCH)
            val reachA = min(near * 2, a.length * .25)
            val reachB = min(near * 2, b.length * .25)
            if (crossing.gap > near || crossing.first < a.from - reachA || crossing.first > a.to + reachA ||
                crossing.second < b.from - reachB || crossing.second > b.to + reachB) continue
            val insideA = crossing.first > a.from + inner(a, reachA) && crossing.first < a.to - inner(a, reachA)
            val insideB = crossing.second > b.from + inner(b, reachB) && crossing.second < b.to - inner(b, reachB)
            // An edge that only ends on the other one does not divide it.
            if (!insideA || insideB) touches(i, crossing.first, reachA)
            if (!insideB || insideA) touches(j, crossing.second, reachB)
        }
        return pieces.indices.flatMap { index ->
            val piece = pieces[index]
            // What ends on an edge that it does not touch goes on behind it.
            divided(piece, starts[index], ends[index], cuts[index],
                piece.openA || piece.teeA && startShift[index] == Double.MAX_VALUE, piece.openB || piece.teeB && endShift[index] == Double.MAX_VALUE)
        }
    }

    /** A crossing this close to an end is the end itself. */
    private fun inner(piece: Piece, reach: Double) = max(reach * 1.5, piece.length * .1)

    private fun divided(piece: Piece, from: Double, to: Double, cuts: List<Double>, openA: Boolean, openB: Boolean): List<EdgeMap.Edge> {
        val shortest = max(.03, piece.length * .08)
        val places = mutableListOf(from)
        for (cut in cuts.sorted()) if (cut - places.last() >= shortest && to - cut >= shortest) places += cut
        places += to
        return places.zipWithNext().mapIndexedNotNull { index, (start, end) ->
            val seenFrom = max(start, piece.seenFrom)
            val seenTo = min(end, piece.seenTo)
            if (index >= PIECES || end <= start || seenTo - seenFrom < (end - start) * .15) return@mapIndexedNotNull null
            EdgeMap.Edge(piece.id * PIECES + index, piece.at(start), piece.at(end), piece.error,
                openA && index == 0, openB && index == places.size - 2, piece.firm, piece.at(seenFrom), piece.at(seenTo), piece.away)
        }
    }

    /** Where two lines come closest to each other. */
    private fun cross(a: Piece, b: Piece): Crossing? {
        val along = dot(a.direction, b.direction)
        val apart = 1 - along * along
        if (apart < MIN_SINE * MIN_SINE) return null
        val between = minus(a.point, b.point)
        val onA = dot(between, a.direction)
        val onB = dot(between, b.direction)
        val first = (along * onB - onA) / apart
        val second = (onB - along * onA) / apart
        return Crossing(first, second, MeshGeometry.distance(a.at(first), b.at(second)))
    }
}
