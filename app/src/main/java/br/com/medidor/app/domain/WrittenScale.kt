package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * Finds the scale of a plan from the sizes written on it. Nothing tells which walls a number belongs to, so each one
 * gives a few possible scales; the right one is where most of the numbers agree.
 */
internal class WrittenScale(private val floor: PlanFloor, private val thickness: Double) {
    /** [sizes] is how many of the written sizes confirm it. */
    data class Found(val pixelsPerMeter: Double, val sizes: Int)

    /** The scales that one text allows, as logarithms compared to the estimated one. */
    private class Vote(val scales: List<Double>, val weight: Double)

    private val guess = FloorPlanMath.pixelsPerMeter(floor)
    private val walls = floor.walls.map(floor::segment)

    /** Null when the texts do not agree on any scale. */
    fun find(texts: List<PlanText>): Found? {
        if (guess == null) return null
        val rooms = PlanRooms.find(floor)
        val votes = texts.flatMap { text -> PlanNotes.read(text.text).map { it to text } }.mapNotNull { (note, text) -> when (note) {
            is PlanNote.Length -> Vote(lengths(note.meters, text), 1.0)
            is PlanNote.Area -> rooms.at(text.at)?.let { Vote(listOf(ln(inside(it) / note.squareMeters) / 2), 1.5) }
            is PlanNote.Perimeter -> rooms.at(text.at)?.let { Vote(listOf(ln((it.perimeterMeters - 4 * wall) / note.meters)), 1.0) }
            is PlanNote.Opening -> null
        } }.map { vote -> Vote(vote.scales.filter { abs(it) <= FARTHEST }, vote.weight) }.filter { it.scales.isNotEmpty() }
        fun agreement(scale: Double) = votes.sumOf { vote -> vote.weight * (1 - vote.scales.minOf { abs(it - scale) } / TOLERANCE).coerceAtLeast(0.0) }
        val best = votes.flatMap { it.scales }.maxByOrNull(::agreement) ?: return null
        val agreeing = votes.mapNotNull { vote -> vote.scales.minBy { abs(it - best) }.takeIf { abs(it - best) < TOLERANCE }?.let { it to vote.weight } }
        if (agreeing.size < MIN_SIZES || agreeing.size < votes.size * MIN_SHARE) return null
        return Found(guess * exp(agreeing.sumOf { it.first * it.second } / agreeing.sumOf { it.second }), agreeing.size)
    }

    /** Meters, at the estimated scale. */
    private val wall get() = thickness / guess!!

    /** The area of a room is written without the walls, while the plan has their middle lines. */
    private fun inside(room: PlanRoom) = (room.areaM2 - room.perimeterMeters * wall / 2).coerceAtLeast(room.areaM2 / 4)

    /** Distances between two walls with the text about halfway, measured between their faces, their middles or around them. */
    private fun lengths(meters: Double, text: PlanText): List<Double> {
        val at = floor.pixel(text.at)
        val along = direction(text.upward)
        val row = PixelLine(at, along)
        val places = walls.filter { abs(it.line?.direction?.dot(along) ?: 1.0) < .1 }
            .mapNotNull { it.line?.intersection(row) }.map { (it - at).dot(along) }.sorted()
        val before = places.filter { it < 0 }
        val after = places.filter { it > 0 }
        return before.flatMap { a -> after.map { b -> a to b } }
            .filter { (a, b) -> abs(a + b) / 2 <= (b - a) * OFF_CENTER + thickness }
            .flatMap { (a, b) -> listOf(b - a - thickness, b - a, b - a + thickness) }
            .filter { it > 0 }.map { ln(it / guess!! / meters) }
    }

    /** Of the text: the usual one of the walls that go the same way, because a photo may be a little crooked. */
    private fun direction(upward: Boolean): PlanPixel {
        val axis = if (upward) PlanPixel(0.0, 1.0) else PlanPixel(1.0, 0.0)
        val sum = walls.map { if (it.vector.dot(axis) < 0) it.vector * -1.0 else it.vector }
            .filter { it.dot(axis) > it.length * .9 }.fold(PlanPixel(0.0, 0.0), PlanPixel::plus)
        return sum.unit() ?: axis
    }

    private companion object {
        /** The estimate can be wrong by this factor, as a logarithm. */
        val FARTHEST = ln(1.7)
        const val TOLERANCE = .025
        const val MIN_SIZES = 3
        const val MIN_SHARE = .3
        /** How far from the middle of its line a size is written, compared to the line. */
        const val OFF_CENTER = .12
    }
}
