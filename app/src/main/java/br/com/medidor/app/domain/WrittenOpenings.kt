package br.com.medidor.app.domain

import kotlin.math.abs

/** Gives doors and windows the kind and the sizes written beside them. */
internal object WrittenOpenings {
    /** Meters from the middle of the text to the opening. */
    private const val REACH = 1.1
    /** A width that differs more than this from what was found belongs to another opening. */
    private const val MAX_DIFFERENCE = .35
    /** Share of a written width that the parts of an opening have to reach, from the first to the last. */
    private const val MIN_SEEN = .5

    fun apply(found: PlanFloor, texts: List<PlanText>): PlanFloor {
        val pixelsPerMeter = FloorPlanMath.pixelsPerMeter(found) ?: return found
        val notes = texts.flatMap { text -> PlanNotes.read(text.text).filterIsInstance<PlanNote.Opening>().map { it to found.pixel(text.at) } }
        val floor = notes.fold(found) { before, (note, place) -> joined(before, note, place, REACH * pixelsPerMeter) }
        // The nearest pairs first: each text is about one opening, and each opening has one text.
        val pairs = notes.indices.flatMap { note -> floor.openings.indices.map { Triple(note, it, distance(floor, floor.openings[it], notes[note].second)) } }
            .filter { it.third <= REACH * pixelsPerMeter }.sortedBy { it.third }
        val used = mutableSetOf<Int>()
        val chosen = mutableMapOf<Int, PlanNote.Opening>()
        for ((note, opening, _) in pairs) if (note !in used && opening !in chosen && fits(floor.openings[opening], notes[note].first)) {
            used += note
            chosen[opening] = notes[note].first
        }
        var result = floor
        for ((index, note) in chosen) {
            val before = floor.openings[index]
            val others = result.copy(openings = result.openings - before)
            // Sizes that do not fit in the wall were read wrong; the kind can still be right.
            val after = listOf(before.written(note), before.written(note.copy(width = null, height = null, sill = null)))
                .firstOrNull { FloorPlanMath.canAddOpening(others, it) } ?: continue
            result = result.copy(openings = result.openings.map { if (it == before) after else it })
        }
        return result
    }

    /** One wide window or sliding door is easily seen as two narrow ones: together they have the width that is written. */
    private fun joined(floor: PlanFloor, note: PlanNote.Opening, place: PlanPixel, reach: Double): PlanFloor {
        val width = note.width ?: return floor
        val near = floor.openings.filter { distance(floor, it, place) <= reach }
        if (near.any { fits(it, note) }) return floor
        val straight = near.filter { it.swing == null }
        // Half moons inside the width of a single window are only lines of what stands by it.
        val groups = if (note.type == OpeningType.WINDOW) listOf(straight, near).distinct() else listOf(straight)
        for (parts in groups.flatMap { group -> group.groupBy { it.wallIndex }.values.filter { it.size > 1 } }) {
            val ranges = parts.mapNotNull { FloorPlanMath.openingRange(floor, it) }
            val start = ranges.minOf { it.start }
            val end = ranges.maxOf { it.endInclusive }
            val length = FloorPlanMath.wallLengthMeters(floor, floor.walls[parts.first().wallIndex]) ?: continue
            val whole = parts.first().copy(type = note.type, widthMeters = end - start, centerFraction = (start + end) / 2 / length, swing = null)
            // Parts on both sides of the text are enough, even when some of the opening between or beside them was not seen.
            val wall = floor.segment(floor.walls[whole.wallIndex])
            val written = (place - wall.start).dot(wall.vector) / wall.vector.dot(wall.vector) * length
            val around = written in start..end && end - start in width * MIN_SEEN..width
            val next = floor.copy(openings = floor.openings - parts.toSet())
            val exact = if (around) whole.copy(widthMeters = width) else whole
            if ((around || fits(whole, note) && parts.all { it.swing == null }) && FloorPlanMath.canAddOpening(next, exact)) return next.copy(openings = next.openings + exact)
        }
        return floor
    }

    /** An arc is always a door, whatever is written near it. */
    private fun fits(opening: PlanOpening, note: PlanNote.Opening) = (opening.swing == null || note.type == OpeningType.DOOR) &&
        (note.width == null || abs(note.width - opening.widthMeters) <= opening.widthMeters * MAX_DIFFERENCE)

    private fun PlanOpening.written(note: PlanNote.Opening): PlanOpening {
        val kind = if (note.type == type) this else typeSwapped().copy(swing = null)
        return kind.copy(widthMeters = note.width ?: widthMeters, heightMeters = note.height ?: kind.heightMeters,
            sillMeters = if (note.type == OpeningType.DOOR) 0.0 else note.sill ?: note.height?.let { sill(it) } ?: kind.sillMeters)
    }

    /** The top of windows and doors is usually in line. */
    private fun sill(height: Double) = (DOOR_TOP - height).coerceAtLeast(0.0)

    private fun distance(floor: PlanFloor, opening: PlanOpening, place: PlanPixel): Double {
        val range = FloorPlanMath.openingRange(floor, opening) ?: return Double.MAX_VALUE
        val wall = floor.segment(floor.walls[opening.wallIndex])
        val length = FloorPlanMath.wallLengthMeters(floor, floor.walls[opening.wallIndex]) ?: return Double.MAX_VALUE
        return PixelSegment(wall.at(range.start / length), wall.at(range.endInclusive / length)).distanceTo(place)
    }

    private const val DOOR_TOP = 2.1
}
