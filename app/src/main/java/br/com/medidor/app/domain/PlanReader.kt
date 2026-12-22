package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tells the walls of a plan, with their doors and windows, from everything else drawn on it. [ink] is how
 * dark each pixel is and [material] marks what looks like the body of a wall: thick strokes and the narrow
 * space between two close lines. Plans that draw each wall as a single line have almost none of it, and
 * then the heaviest lines are the walls. All sizes come from the scale, given by [pixelsPerMeter].
 */
internal class PlanReader(private val ink: PlanRaster, private val material: PlanRaster, private val pixelsPerMeter: Double) {
    private data class Gap(val start: Double, val end: Double, val type: OpeningType)

    /** One wall while it is put together, along the rows of its view. */
    private class Line(var offset: Double, var start: Double, var end: Double, val thickness: Double, var last: WallBar) {
        val gaps = mutableListOf<Gap>()
        val length get() = end - start
    }

    private val finder = WallFinder(pixelsPerMeter)
    private fun px(meters: Double) = meters * pixelsPerMeter

    /** [strokes] finds the straight strokes of an image that are neither horizontal nor vertical. */
    fun read(strokes: (PlanRaster) -> List<PixelSegment> = { emptyList() }): PlanRecognitionDraft {
        var views = PlanView.both(ink, material)
        var found = finder.find(views)
        val angled = angled(found, strokes)
        if (angled.isNotEmpty()) {
            // Read by rows and columns, an angled wall is a stair of short pieces that also spoils the walls it meets.
            views = PlanView.both(ink.without(angled), material.without(angled))
            found = finder.find(views)
        }
        val lines = walls(views, found).mapIndexed { side, all -> all.filterNot { isLeftover(segment(side, it), angled) } }
        val slanted = angled.map { reachWalls(it.segment, lines) }
        val walls = lines.flatMapIndexed { side, all -> all.map { segment(side, it) to it.gaps.map { gap -> opening(it, gap) } } } +
            slanted.map { it to emptyList() }
        val kept = WallGroups(pixelsPerMeter).building(walls.map { it.first }).take(MAX_WALLS)
        return PlanRecognitionDraft(kept.map { PlanWall(point(walls[it].first.start), point(walls[it].first.end)) },
            kept.flatMapIndexed { index, wall -> walls[wall].second.map { it.copy(wallIndex = index) } })
    }

    private fun opening(line: Line, gap: Gap): PlanOpening {
        val window = gap.type == OpeningType.WINDOW
        return PlanOpening(0, gap.type, ((gap.start + gap.end) / 2 - line.start) / line.length,
            (gap.end - gap.start) / pixelsPerMeter, if (window) .9 else 0.0, if (window) 1.1 else 2.1)
    }

    private fun segment(side: Int, line: Line) = PlanView.segment(side, line.offset, line.start, line.end)

    private fun point(pixel: PlanPixel) = PlanPoint((pixel.x / ink.width).coerceIn(0.0, 1.0).toFloat(),
        (pixel.y / ink.height).coerceIn(0.0, 1.0).toFloat())

    // Angled walls

    private fun angled(found: FoundWalls, strokes: (PlanRaster) -> List<PixelSegment>): List<AngledPlanWalls.Body> {
        val lines = found.heavy != null
        val mask = if (lines) ink.drawn() else material
        val candidates = AngledPlanWalls.merge(strokes(mask).filter(AngledPlanWalls::isAngled), px(.13))
        val bodies = candidates.mapNotNull { AngledPlanWalls.body(it, mask, px(if (lines) .1 else .42)) }
            .filter { AngledPlanWalls.isAngled(it.segment) && it.segment.vector.length >= maxOf(px(.8), it.thickness * 3) }
        val result = mutableListOf<AngledPlanWalls.Body>()
        for (body in bodies.sortedByDescending { it.segment.vector.length }) {
            val repeated = result.any { it.segment.distanceTo(body.segment.at(.5)) < maxOf(it.thickness, px(.2)) }
            if (!repeated) result += body
        }
        return result
    }

    private fun PlanRaster.without(walls: List<AngledPlanWalls.Body>) =
        walls.fold(this) { raster, wall -> raster.without(wall.segment, wall.thickness / 2 + px(.03)) }

    /** Short pieces at the ends of an angled wall, where it was thicker than what was taken out. */
    private fun isLeftover(piece: PixelSegment, angled: List<AngledPlanWalls.Body>) = piece.vector.length < px(.6) &&
        angled.any { it.segment.distanceTo(piece.at(.5)) < it.thickness + px(.1) }

    /** Takes both ends of an angled wall, and the ends of the walls it meets, to where they cross. */
    private fun reachWalls(wall: PixelSegment, lines: List<List<Line>>): PixelSegment {
        val line = wall.line ?: return wall
        val reach = px(.45)
        fun end(from: PlanPixel): PlanPixel {
            val (crossing, place) = lines.flatMapIndexed { side, all -> all.map { side to it } }.mapNotNull { (side, other) ->
                val segment = segment(side, other)
                val place = segment.line?.let(line::intersection) ?: return@mapNotNull null
                (side to other to place).takeIf { place.distanceTo(from) <= reach && segment.distanceTo(place) <= reach }
            }.minByOrNull { it.second.distanceTo(from) } ?: return from
            val (side, other) = crossing
            val along = if (side == 0) place.x else place.y
            if (along < other.start || abs(along - other.start) < px(.35)) other.start = along
            else if (along > other.end || abs(along - other.end) < px(.35)) other.end = along
            return place
        }
        return PixelSegment(end(wall.start), end(wall.end))
    }

    // Walls with their doors and windows

    private fun walls(views: List<PlanView>, found: FoundWalls): List<List<Line>> {
        fun lines(bars: List<List<WallBar>>) = bars.indices.map { side -> lines(views[side], bars[side], bars[1 - side], found) }
        val single = found.heavy != null
        val first = lines(found.bars)
        val bars = if (!single) found.bars else found.bars.mapIndexed { side, all ->
            all.filterNot { isLeaf(it.offset, it.start.toDouble(), it.end.toDouble(), first[1 - side]) }
        }
        val lines = if (!single) first else lines(bars)
        for (side in views.indices) reachCorners(views[side], lines[side], lines[1 - side], bars[1 - side])
        // The sides of a window and what is left of the leaves are lines too.
        return if (!single) lines else lines.mapIndexed { side, all ->
            all.filterNot { it.length < px(.4) || isLeaf(it.offset, it.start, it.end, lines[1 - side]) }
        }
    }

    private fun lines(view: PlanView, bars: List<WallBar>, crossing: List<WallBar>, found: FoundWalls): List<Line> {
        val lines = mutableListOf<Line>()
        for (bar in bars.sortedBy { it.start }) {
            // A single line does not tell how thick the wall is.
            val thickness = if (found.heavy == null) bar.thickness else px(.16)
            var type: OpeningType? = null
            val line = lines.filter {
                abs(it.last.offsetAt(it.end) - bar.offsetAt(bar.start.toDouble())) <= px(.12) && bar.start > it.end - px(.15)
            }.maxByOrNull { it.end }?.takeIf {
                val gap = bar.start - it.end
                type = if (gap <= px(.3)) null else opening(view, it.last, bar, maxOf(thickness, it.thickness), crossing)
                gap <= px(.3) || type != null
            } ?: Line(bar.offset, bar.start.toDouble(), bar.start.toDouble(), thickness, bar).also { lines += it }
            type?.let { line.gaps += Gap(line.end, bar.start.toDouble(), it) }
            line.offset = (line.offset * line.length + bar.offset * bar.length) / (line.length + bar.length)
            line.gaps += windows(view, bar, thickness, found)
            line.end = maxOf(line.end, bar.end.toDouble())
            line.last = bar
        }
        return lines
    }

    /** Where walls are single lines, the leaf of an open door looks like one more: as long as the door, from one of its sides. */
    private fun isLeaf(offset: Double, start: Double, end: Double, crossing: List<Line>): Boolean = crossing.any { wall ->
        wall.gaps.any { it.type == OpeningType.DOOR && minOf(abs(offset - it.start), abs(offset - it.end)) < px(.12) &&
            minOf(abs(start - wall.offset), abs(end - wall.offset)) < px(.2) && end - start < (it.end - it.start) * 1.3 + px(.1) }
    }

    /** Between two pieces of the same wall: the lines of a window, or the clear space of a door. */
    private fun opening(view: PlanView, before: WallBar, after: WallBar, thickness: Double, crossing: List<WallBar>): OpeningType? {
        val from = before.offsetAt(before.end.toDouble())
        val to = after.offsetAt(after.start.toDouble())
        return opening(view, before.end, after.start, thickness, crossing, certain = false) { x ->
            from + (to - from) * (x - before.end) / (after.start - before.end)
        }
    }

    /** With [certain], an empty space is not enough: the leaf of the door has to be there. */
    private fun opening(view: PlanView, start: Int, end: Int, thickness: Double, crossing: List<WallBar>, certain: Boolean,
                        offset: (Double) -> Double): OpeningType? {
        val meters = (end - start) / pixelsPerMeter
        val margin = px(.04).roundToInt()
        val sections = WallSection.along(view.ink, start + margin, end - margin, thickness + px(.08), offset)
        if (meters !in .3..3.4 || sections.isEmpty()) return null
        val double = sections.count { it.strokes >= 2 } / sections.size.toDouble()
        val single = sections.count { it.strokes >= 1 } / sections.size.toDouble()
        return when {
            double >= .7 -> OpeningType.WINDOW
            meters in .5..1.7 && hasLeaf(view, start, end, thickness, crossing, offset) -> OpeningType.DOOR
            single >= .8 && !certain -> OpeningType.WINDOW
            meters in .5..1.7 && !certain -> OpeningType.DOOR
            else -> null
        }
    }

    /** An open door is drawn as a line as long as the gap, leaving one of its sides. A wall there is not a door. */
    private fun hasLeaf(view: PlanView, start: Int, end: Int, thickness: Double, crossing: List<WallBar>, offset: (Double) -> Double): Boolean {
        val reach = px(.09).roundToInt()
        val from = (thickness / 2 + px(.08)).roundToInt()
        val to = ((end - start) * .85).roundToInt()
        if (to - from < px(.2)) return false
        return listOf(start, end).any { side ->
            val center = offset(side.toDouble()).roundToInt()
            listOf(-1, 1).any { direction ->
                val middle = center + direction * (from + to) / 2
                crossing.none { middle in it.start..it.end && abs(it.offsetAt(middle.toDouble()) - side) < it.thickness / 2 + reach } &&
                    (from..to).count { step -> (-reach..reach).any { view.ink[side + it, center + direction * step] > WallSection.INK } } >=
                    (to - from + 1) * .9
            }
        }
    }

    /** Stretches where the wall is drawn lighter than the rest of it, or with more lines. */
    private fun windows(view: PlanView, bar: WallBar, thickness: Double, found: FoundWalls): List<Gap> {
        val open = if (found.heavy != null) besideLine(view, bar) else {
            val sections = WallSection.along(view.ink, bar, thickness + px(.04))
            val usual = sections.map { it.ink }.median()
            if (usual >= .5) sections.map { it.ink < usual * .62 }
            else sections.map { it.strokes >= 3 || found.solid && it.strokes == 2 }
        }
        val result = mutableListOf<Gap>()
        var start = -1
        var last = -1
        for (index in 0..open.size) {
            val on = index < open.size && open[index]
            if (on) { if (start < 0) start = index; last = index }
            if (start >= 0 && (index == open.size || index - last > px(.35))) {
                if ((last - start) / pixelsPerMeter in .35..3.4)
                    result += Gap(bar.start + start.toDouble(), bar.start + last + 1.0, OpeningType.WINDOW)
                start = -1
            }
        }
        return result
    }

    /** On a wall of a single line, a window has one more line at each side, or thinner lines in its place. */
    private fun besideLine(view: PlanView, bar: WallBar): List<Boolean> {
        val near = bar.thickness / 2 + px(.01)
        val far = px(.17)
        fun side(direction: Int) = WallSection.along(view.ink, bar.start, bar.end, far - near) { bar.offsetAt(it) + direction * (near + far) / 2 }
        val line = WallSection.along(view.ink, bar)
        val usual = line.map { it.ink }.median()
        return side(-1).zip(side(1)) { above, below -> above.strokes > 0 && below.strokes > 0 }
            .zip(line) { beside, own -> beside || own.ink < usual * .62 }
    }

    /** A door or window right beside a corner has no piece of wall on that side to be joined to. */
    private fun reachCorners(view: PlanView, lines: List<Line>, crossing: List<Line>, bars: List<WallBar>) {
        // Furniture and texts lead nowhere.
        val walls = crossing.filter { it.length > px(1.0) }
        for (line in lines) for (forward in listOf(true, false)) {
            val end = if (forward) line.end else line.start
            val other = if (forward) line.start else line.end
            val attached = crossing.any { line.offset in it.start - px(.3)..it.end + px(.3) && abs(it.offset - other) < px(.3) }
            if (line.length < px(1.3) && !attached) continue
            val target = walls.filter { line.offset in it.start - px(.3)..it.end + px(.3) }
                .filter { if (forward) it.offset - it.thickness / 2 > end + px(.3) else it.offset + it.thickness / 2 < end - px(.3) }
                .minByOrNull { abs(it.offset - end) } ?: continue
            val face = target.offset + (if (forward) -1 else 1) * target.thickness / 2
            val from = minOf(end, face)
            val to = maxOf(end, face)
            val type = opening(view, from.roundToInt(), to.roundToInt(), line.thickness, bars, certain = true) { line.offset } ?: continue
            line.gaps += Gap(from, to, type)
            if (forward) line.end = target.offset else line.start = target.offset
        }
    }

    private companion object {
        const val MAX_WALLS = 300
    }
}
