package br.com.medidor.app.domain

import kotlin.math.exp
import kotlin.math.ln

/**
 * The size of a plan that says nothing about it. Doors are made in a few widths and most walls have about the same
 * thickness, so together they tell how many pixels a meter has, a little more or less.
 */
internal object PlanSize {
    private const val USUAL_DOOR = .8
    private const val MIN_DOOR = .5
    private const val MAX_DOOR = 1.1
    /** How much the thickness of the walls counts, in doors: it varies more from plan to plan. */
    private const val WALL_WEIGHT = 1.5

    /**
     * The floor once the line from [start] to [end] is known to have [meters]. Openings found in the photo grow or
     * shrink with a scale that was only a guess; the ones that someone typed keep their size.
     */
    fun corrected(floor: PlanFloor, start: PlanPoint, end: PlanPoint, meters: Double): PlanFloor? {
        val next = floor.copy(referenceStart = start, referenceEnd = end, knownMeters = meters, scaleEstimated = false)
        val after = FloorPlanMath.pixelsPerMeter(next) ?: return null
        val before = FloorPlanMath.pixelsPerMeter(floor)?.takeIf { floor.scaleEstimated } ?: return next
        return next.copy(openings = next.openings.map { it.copy(widthMeters = it.widthMeters * before / after) })
    }

    /** Everything [ratio] times bigger. Only for a floor whose size was estimated. */
    fun resized(floor: PlanFloor, ratio: Double): PlanFloor = floor.copy(knownMeters = floor.knownMeters * ratio,
        openings = floor.openings.map { it.copy(widthMeters = it.widthMeters * ratio) })

    fun pixelsPerMeter(reading: PlanReading): Double {
        val byWalls = reading.thickness / MaskPlanReader.USUAL_THICKNESS
        val widths = reading.openings.filter { it.type == OpeningType.DOOR }.map { it.leaf ?: it.width }.sorted()
        // Double and sliding doors are wider than the others and say nothing.
        val usual = widths.getOrNull((widths.size - 1) / 2) ?: return byWalls
        val doors = widths.filter { it in usual * MIN_DOOR / USUAL_DOOR..usual * MAX_DOOR / USUAL_DOOR }
        val byDoors = doors.average() / USUAL_DOOR
        return exp((ln(byDoors) * doors.size + ln(byWalls) * WALL_WEIGHT) / (doors.size + WALL_WEIGHT))
    }
}
