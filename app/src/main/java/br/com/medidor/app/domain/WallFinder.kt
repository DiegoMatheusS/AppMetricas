package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/** A plan as it is, or with rows and columns swapped to read its vertical walls the same way as the horizontal ones. */
internal class PlanView(val ink: PlanRaster, val material: PlanRaster) {
    companion object {
        /** First for the horizontal walls, then for the vertical ones. */
        fun both(ink: PlanRaster, material: PlanRaster) = listOf(PlanView(ink, material), PlanView(ink.turned(), material.turned()))

        /** From along and across the rows of a view to the plan. */
        fun segment(side: Int, offset: Double, start: Double, end: Double) =
            if (side == 0) PixelSegment(PlanPixel(start, offset), PlanPixel(end, offset))
            else PixelSegment(PlanPixel(offset, start), PlanPixel(offset, end))
    }
}

/**
 * The bands of ink that are walls, for each view. With [heavy], each wall is a single line with at least that
 * much ink. Otherwise walls have a body, [solid] when it is filled in and not just two lines.
 */
internal class FoundWalls(val bars: List<List<WallBar>>, val heavy: Double?, val solid: Boolean)

/** Decides how the walls of a plan were drawn and which of its bands of ink are walls. */
internal class WallFinder(private val pixelsPerMeter: Double) {
    private val groups = WallGroups(pixelsPerMeter)
    private fun px(meters: Double) = meters * pixelsPerMeter

    fun find(views: List<PlanView>): FoundWalls {
        val framed = without(views.map(::bodies) + views.map(::lines), groups::frame)
        val bodies = framed.take(2).map(::withoutNeighbors)
        val lines = framed.drop(2)
        val weights = lines.mapIndexed { side, bars -> bars.map { WallSection.weight(views[side].ink, it) } }
        // Walls are drawn with the heaviest lines of the plan.
        val heavy = (weighted(weights.flatten().zip(lines.flatten().map { it.length })) ?: 0.0) * .65
        val walls = lines.mapIndexed { side, bars -> bars.filterIndexed { index, _ -> weights[side][index] >= heavy } }
        return if (areSingleLines(views, bodies, walls)) FoundWalls(walls.map(::withoutNeighbors), heavy, solid = false)
        else withBody(views, bodies)
    }

    /** A wrong scale or a photo of something else must not give so many pieces that the reading never ends. */
    private fun pieces(mask: PlanRaster): List<WallBar> =
        WallBars.find(mask, px(.25).roundToInt().coerceAtLeast(SHORTEST), px(1.0).roundToInt().coerceAtLeast(SHORTEST * 4))
            .sortedByDescending { it.length }.take(MOST)

    /** Thick strokes and pairs of close lines. */
    private fun bodies(view: PlanView): List<WallBar> =
        pieces(view.material).filter {
            it.length >= it.thickness * 1.5 && it.thickness <= px(.42) &&
                // A line blurred by the photo is wide but pale, so what counts is how much ink it has.
                if (isSolid(view, it)) it.thickness >= px(.08) || WallSection.weight(view.ink, it) >= px(.05)
                else it.thickness >= px(.07) && strokes(view, it) >= 2
        }

    private fun lines(view: PlanView): List<WallBar> =
        pieces(view.ink.drawn()).map {
            // Blurred, the lines of a window touch the line of its wall: the wall is as thick as it is without them.
            if (it.thickness < px(MAX_LINE)) it else it.copy(thickness = drawnAcross(view, it, .25))
        }.filter { it.thickness < px(MAX_LINE) }

    /** In such plans only the windows have a body, with their glass inside. A bold line is still a line. */
    private fun areSingleLines(views: List<PlanView>, bodies: List<List<WallBar>>, lines: List<List<WallBar>>): Boolean {
        val walls = bodies.mapIndexed { side, bars ->
            bars.filter { if (isSolid(views[side], it)) drawnAcross(views[side], it, .5) >= px(.1) else strokes(views[side], it) < 3 }
        }
        val alone = lines.mapIndexed { side, bars ->
            bars.filter { line ->
                walls[side].none { abs(it.offset - line.offset) <= it.thickness / 2 + px(.05) && overlap(it, line) > line.length * .6 }
            }
        }
        return walls.total() < alone.total() * .35
    }

    private fun withBody(views: List<PlanView>, bodies: List<List<WallBar>>): FoundWalls {
        val usual = weighted(bodies.flatten().filter { it.length > px(1.0) }.map { it.thickness to it.length }) ?: px(.2)
        val possible = bodies.map { bars -> bars.filter { it.thickness <= usual * 1.4 } }
        val solid = possible.mapIndexed { side, bars -> bars.filter { isSolid(views[side], it) } }.total() > possible.total() * .5
        // Where walls are filled in, whatever is not is furniture, unless it is a wall with many windows.
        val filled = if (!solid) possible else possible.mapIndexed { side, bars -> bars.filter { solidShare(views[side], it) > .15 } }
        return FoundWalls(without(filled, groups::smallObjects), heavy = null, solid = solid)
    }

    private fun List<List<WallBar>>.total() = sumOf { bars -> bars.sumOf { it.length } }

    private fun overlap(a: WallBar, b: WallBar) = minOf(a.end, b.end) - maxOf(a.start, b.start)

    /** The lists of [bars] go in pairs, one for each view. */
    private fun without(bars: List<List<WallBar>>, unwanted: (List<PixelSegment>) -> Set<Int>): List<List<WallBar>> {
        val all = bars.flatMapIndexed { list, own -> own.map { list to it } }
        val out = unwanted(all.map { (list, bar) -> PlanView.segment(list % 2, bar.offset, bar.start.toDouble(), bar.end.toDouble()) })
        return bars.indices.map { list -> all.filterIndexed { index, bar -> bar.first == list && index !in out }.map { it.second } }
    }

    /** Furniture against a wall is a shorter band beside a longer one. */
    private fun withoutNeighbors(bars: List<WallBar>): List<WallBar> = bars.filter { bar ->
        bars.none {
            it.length > bar.length && overlap(it, bar) > bar.length * .7 &&
                abs(it.offsetAt((bar.start + bar.end) / 2.0) - bar.offset) < px(.45)
        }
    }

    /** Value that is only exceeded in a small part of the length: high, but not that of an odd piece. */
    private fun weighted(values: List<Pair<Double, Int>>): Double? {
        val limit = values.sumOf { it.second } * .85
        var sum = 0.0
        return values.sortedBy { it.first }.firstOrNull { sum += it.second; sum >= limit }?.first
    }

    /** Pixels drawn across the bar, in the column that is thicker than that [share] of them. */
    private fun drawnAcross(view: PlanView, bar: WallBar, share: Double): Double {
        val height = bar.thickness * 1.5 + 2
        return WallSection.along(view.ink, bar, height).map { it.covered * height }.sorted().let { it[(it.size * share).toInt()] }
    }

    private fun isSolid(view: PlanView, bar: WallBar) = solidShare(view, bar) > .5

    private fun solidShare(view: PlanView, bar: WallBar) =
        WallSection.along(view.ink, bar).count { it.covered >= .75 } / bar.length.toDouble()

    private fun strokes(view: PlanView, bar: WallBar) =
        WallSection.along(view.ink, bar, bar.thickness + px(.04)).map { it.strokes.toDouble() }.median()

    private companion object {
        /** Meters. A thicker line is the body of a wall. */
        const val MAX_LINE = .11
        /** Pixels. */
        const val SHORTEST = 10
        const val MOST = 600
    }
}
