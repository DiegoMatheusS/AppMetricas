package br.com.medidor.app.domain

/**
 * Takes away what looks like a wall with a window but goes from the building to nowhere: the lines of a balcony, of a
 * roof or of the sizes around the plan. In a real wall there is always another one after the last window. Short pieces
 * that stand alone are taken away too: they are lines of the furniture.
 */
internal object LooseEnds {
    /** In thicknesses of a wall. */
    private const val TOUCH = 1.2
    private const val SHORT = 2.0
    /** Share of the loose stretch that is door or window. */
    private const val OPEN = .4
    /** The longest piece that can stand alone without being a wall, in thicknesses. */
    private const val PIECE = 8.0

    fun cut(reading: PlanReading): PlanReading = ends(joined(reading))

    /** Without the short pieces that neither meet another wall nor go on, after a passage, in the line of a long one. */
    private fun joined(reading: PlanReading): PlanReading {
        val kept = reading.walls.indices.filter { index ->
            val wall = reading.walls[index]
            val reach = reading.thickness * TOUCH
            val long = reading.thickness * PIECE
            wall.vector.length > long || reading.walls.indices.any { it != index && reaches(wall, reading.walls[it], reach, long) }
        }
        return PlanReading(kept.map { reading.walls[it] },
            reading.openings.filter { it.wall in kept }.map { it.copy(wall = kept.indexOf(it.wall)) }, reading.thickness)
    }

    private fun reaches(wall: PixelSegment, other: PixelSegment, reach: Double, long: Double): Boolean =
        meeting(wall, other, reach) != null || listOf(wall.start, wall.end).any { other.distanceTo(it) <= reach } ||
            other.vector.length > long && listOf(wall.start, wall.end).all { end -> other.line?.let { it.distanceTo(end) <= reach / 2 } == true }

    private fun ends(reading: PlanReading): PlanReading {
        val openings = mutableListOf<FoundOpening>()
        val walls = reading.walls.mapIndexed { index, wall ->
            val own = reading.openings.filter { it.wall == index }
            val length = wall.vector.length
            val direction = wall.vector.unit() ?: return@mapIndexed wall
            val meetings = (reading.walls - wall).mapNotNull { other -> meeting(wall, other, reading.thickness * TOUCH) }
            fun isLoose(from: Double, to: Double) = to - from > reading.thickness * SHORT &&
                own.sumOf { (minOf(it.end, to) - maxOf(it.start, from)).coerceAtLeast(0.0) } > (to - from) * OPEN
            val start = meetings.minOrNull()?.takeIf { isLoose(0.0, it) } ?: 0.0
            val end = meetings.maxOrNull()?.takeIf { isLoose(it, length) } ?: length
            if (end - start < reading.thickness) return@mapIndexed wall.also { openings += own }
            openings += own.filter { it.start >= start - 1 && it.end <= end + 1 }.map { it.copy(start = (it.start - start).coerceAtLeast(0.0), end = it.end - start) }
            PixelSegment(wall.start + direction * start, wall.start + direction * end)
        }
        return PlanReading(walls, openings, reading.thickness)
    }

    /** Where [other] arrives at [wall], in pixels from its start, or null when they do not meet. */
    private fun meeting(wall: PixelSegment, other: PixelSegment, reach: Double): Double? {
        val place = wall.line?.let { line -> other.line?.let(line::intersection) } ?: return null
        if (wall.distanceTo(place) > reach || other.distanceTo(place) > reach) return null
        return wall.fractionOf(place) * wall.vector.length
    }
}
