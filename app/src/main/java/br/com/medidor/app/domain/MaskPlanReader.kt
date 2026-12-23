package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/** What the network sees in each pixel of a plan, from 0 to 255. [walls] go on through their doors and windows. */
internal class PlanMasks(val walls: PlanRaster, val doors: PlanRaster, val windows: PlanRaster)

/** Along its wall, in pixels from where the wall starts. [leaf] is the width of the door itself, when its arc is drawn. */
internal data class FoundOpening(val wall: Int, val start: Double, val end: Double, val type: OpeningType,
                                 val swing: DoorSwing? = null, val leaf: Double? = null) {
    val width get() = end - start
}

/** What was found in a plan, still in pixels. [thickness] is the usual one of its walls. */
internal class PlanReading(val walls: List<PixelSegment>, val openings: List<FoundOpening>, val thickness: Double)

/**
 * Turns the masks of a plan into straight walls that meet at their corners, with their doors and windows. Every
 * size is told by the thickness of the walls, so the scale of the plan does not need to be known.
 */
internal class MaskPlanReader(private val masks: PlanMasks) {
    private class Line(var offset: Double, var start: Double, var end: Double) {
        val length get() = end - start

        /** Horizontal in the first side; in the second one rows and columns were swapped. */
        fun onSide(side: Int) = if (side == 0) PixelSegment(PlanPixel(start, offset), PlanPixel(end, offset))
            else PixelSegment(PlanPixel(offset, start), PlanPixel(offset, end))
    }

    private val drawn = masks.walls.on()
    private val thick = WallBars.thickness(drawn)

    /** [strokes] finds the straight strokes of an image that are neither horizontal nor vertical. */
    fun read(strokes: (PlanRaster) -> List<PixelSegment> = { emptyList() }): PlanReading? {
        if (thick <= 0) return null
        val angled = angled(strokes(drawn))
        val rest = angled.fold(drawn) { raster, wall -> raster.without(wall.segment, wall.thickness / 2 + 1) }
        val lines = listOf(lines(rest), lines(rest.turned()))
        lines.forEachIndexed { side, own -> own.forEach { reachCorners(it, lines[1 - side]) } }
        val straight = lines.flatMapIndexed { side, own ->
            own.filter { it.length > thick * 1.5 }.map { it.onSide(side) }
        }.filterNot { piece -> piece.vector.length < thick * 4 && angled.any { it.segment.distanceTo(piece.at(.5)) < it.thickness * 1.5 } }
        val all = straight + angled.map { it.segment }
        val walls = WallGroups(thick / USUAL_THICKNESS).building(all).map(all::get)
        if (walls.isEmpty()) return null
        return PlanReading(walls, walls.flatMapIndexed { index, wall -> openings(index, wall) }, thick)
    }

    private fun lines(mask: PlanRaster): List<Line> {
        val bars = WallBars.find(mask, (thick * 1.3).roundToInt().coerceAtLeast(3), (thick * 5).roundToInt())
            .filter { it.thickness <= thick * 2.6 && it.length >= it.thickness * 1.4 }.sortedBy { it.start }
        val lines = mutableListOf<Line>()
        for (bar in bars) {
            val before = lines.filter { abs(it.offset - bar.offset) <= thick * .7 && bar.start - it.end <= thick * 1.5 }.maxByOrNull { it.end }
            if (before == null) { lines += Line(bar.offset, bar.start.toDouble(), bar.end.toDouble()); continue }
            before.offset = (before.offset * before.length + bar.offset * bar.length) / (before.length + bar.length)
            before.end = maxOf(before.end, bar.end.toDouble())
        }
        return lines
    }

    /** The mask of a wall ends at the outer face of the one it meets; the wall itself ends at the middle of it. */
    private fun reachCorners(line: Line, crossing: List<Line>) {
        val reach = thick * 1.6
        fun meeting(end: Double) = crossing.filter { abs(it.offset - end) <= reach && line.offset in it.start - reach..it.end + reach }
            .minByOrNull { abs(it.offset - end) }
        meeting(line.start)?.let { line.start = it.offset }
        meeting(line.end)?.let { line.end = it.offset }
    }

    private fun angled(strokes: List<PixelSegment>): List<AngledPlanWalls.Body> {
        val bodies = AngledPlanWalls.merge(strokes.filter(AngledPlanWalls::isAngled), thick)
            .mapNotNull { AngledPlanWalls.body(it, drawn, thick * 2.6) }
            .filter { AngledPlanWalls.isAngled(it.segment) && it.segment.vector.length >= thick * 4 }
        val result = mutableListOf<AngledPlanWalls.Body>()
        for (body in bodies.sortedByDescending { it.segment.vector.length })
            if (result.none { it.segment.distanceTo(body.segment.at(.5)) < it.thickness * 1.2 }) result += body
        return result
    }

    private fun openings(index: Int, wall: PixelSegment): List<FoundOpening> {
        val line = wall.line ?: return emptyList()
        val across = line.direction.normal()
        val reach = (thick * .3).roundToInt()
        fun share(raster: PlanRaster, place: Int) = (-reach..reach).sumOf { step ->
            val pixel = line.origin + line.direction * (place + .5) + across * step.toDouble()
            raster[pixel.x.toInt(), pixel.y.toInt()]
        } / (255.0 * (2 * reach + 1))
        val types = (0 until wall.vector.length.toInt()).map { place ->
            val door = share(masks.doors, place)
            val window = share(masks.windows, place)
            when { maxOf(door, window) < .4 -> null; door >= window -> OpeningType.DOOR; else -> OpeningType.WINDOW }
        }
        val found = mutableListOf<FoundOpening>()
        var start = 0
        for (place in 1..types.size) if (place == types.size || types[place] != types[start]) {
            types[start]?.let { type ->
                val before = found.lastOrNull()
                if (before != null && before.type == type && start - before.end < thick * .6) found[found.lastIndex] = before.copy(end = place.toDouble())
                else found += FoundOpening(index, start.toDouble(), place.toDouble(), type)
            }
            start = place
        }
        return found.filter { it.width >= thick * 1.5 }
    }

    companion object {
        /** Meters. Most walls are a little thinner or thicker than this. */
        const val USUAL_THICKNESS = .15
    }
}
