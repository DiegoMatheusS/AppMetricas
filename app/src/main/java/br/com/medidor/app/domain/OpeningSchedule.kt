package br.com.medidor.app.domain

import kotlin.math.roundToInt

/** Doors and windows of the same size, as listed in a technical drawing: P1, P2, J1. Sizes are in centimeters. */
data class OpeningKind(val type: OpeningType, val width: Int, val height: Int, val sill: Int)

/** Codes are shared by all floors, so that P1 is the same door everywhere in the project. */
class OpeningSchedule(plan: ArchitectPlan) {
    /** Openings that no longer fit their wall are not drawn anywhere, so they are not counted either. */
    private val counted = plan.floors.flatMap { floor ->
        floor.openings.filter { FloorPlanMath.openingRange(floor, it) != null }.map(::kind)
    }.groupingBy { it }.eachCount()

    private val codes: Map<OpeningKind, String> = OpeningType.entries.flatMap { type ->
        counted.keys.filter { it.type == type }.sortedWith(compareBy({ it.width }, { it.height }, { it.sill }))
            .mapIndexed { index, kind -> kind to (if (type == OpeningType.DOOR) "P" else "J") + (index + 1) }
    }.toMap()

    /** Code, kind and how many there are, doors first. */
    val rows: List<Triple<String, OpeningKind, Int>> = codes.map { (kind, code) -> Triple(code, kind, counted.getValue(kind)) }

    fun code(opening: PlanOpening): String? = codes[kind(opening)]

    private fun kind(opening: PlanOpening) = OpeningKind(opening.type, centimeters(opening.widthMeters),
        centimeters(opening.heightMeters), centimeters(opening.sillMeters))

    private fun centimeters(meters: Double) = (meters * 100).roundToInt()
}
