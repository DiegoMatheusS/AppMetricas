package br.com.medidor.app.domain

import kotlin.math.hypot

internal data class PlanRecognitionDraft(val walls: List<PlanWall>, val openings: List<PlanOpening>)

internal object PlanRecognition {
    private const val JOIN_METERS = .2

    /** Add reviewed suggestions while retaining existing walls and their opening indices. */
    fun apply(floor: PlanFloor, draft: PlanRecognitionDraft, selected: Set<Int>,
              doors: Boolean, windows: Boolean): PlanFloor {
        val walls = floor.walls.toMutableList()
        val mapping = mutableMapOf<Int, Int>()
        fun near(a: PlanPoint, b: PlanPoint) = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()) < .015
        val order = selected.filter { it in draft.walls.indices }.sorted()
        for ((index, candidate) in order.zip(joined(floor, order.map(draft.walls::get)))) {
            val existing = walls.indexOfFirst {
                near(it.start, candidate.start) && near(it.end, candidate.end) ||
                    near(it.start, candidate.end) && near(it.end, candidate.start)
            }
            if (existing >= 0) mapping[index] = existing else if (walls.size < 300) {
                mapping[index] = walls.size
                walls += candidate
            }
        }
        var updated = floor.copy(walls = walls)
        for (opening in draft.openings) {
            if (opening.type == OpeningType.DOOR && !doors || opening.type == OpeningType.WINDOW && !windows) continue
            val wall = mapping[opening.wallIndex] ?: continue
            // The wall may run the other way or have been joined to another: the place in the plan is what counts.
            val place = floor.segment(draft.walls[opening.wallIndex]).at(opening.centerFraction)
            val candidate = opening.copy(wallIndex = wall, centerFraction = floor.segment(updated.walls[wall]).fractionOf(place))
            if (FloorPlanMath.canAddOpening(updated, candidate))
                updated = updated.copy(openings = updated.openings + candidate)
        }
        return updated
    }

    /**
     * The strokes found in a photo stop a little before or after the wall they should reach, up to about its
     * thickness. Each end goes to where the two lines meet, so that corners join and rooms close.
     */
    private fun joined(floor: PlanFloor, found: List<PlanWall>): List<PlanWall> {
        val reach = (FloorPlanMath.pixelsPerMeter(floor) ?: return found) * JOIN_METERS
        val segments = (found + floor.walls).map(floor::segment)
        return found.mapIndexed { index, wall ->
            val segment = segments[index]
            val line = segment.line ?: return@mapIndexed wall
            fun meeting(end: PlanPixel): PlanPoint? = segments.indices.filter { it != index }
                .mapNotNull { other ->
                    segments[other].line?.let(line::intersection)?.takeIf { segments[other].distanceTo(it) <= reach }
                }
                .minByOrNull { it.distanceTo(end) }?.takeIf { it.distanceTo(end) <= reach }?.let(floor::pointAt)
            PlanWall(meeting(segment.start) ?: wall.start, meeting(segment.end) ?: wall.end)
                .takeIf { floor.segment(it).vector.length > reach } ?: wall
        }
    }

    fun nearest(draft: PlanRecognitionDraft, point: PlanPoint): Int? =
        draft.walls.indices.minByOrNull { index ->
            val wall = draft.walls[index]
            val dx = wall.end.x - wall.start.x
            val dy = wall.end.y - wall.start.y
            val fraction = (((point.x - wall.start.x) * dx + (point.y - wall.start.y) * dy) /
                (dx * dx + dy * dy).coerceAtLeast(.000001f)).coerceIn(0f, 1f)
            hypot((point.x - wall.start.x - dx * fraction).toDouble(),
                (point.y - wall.start.y - dy * fraction).toDouble())
        }
}
