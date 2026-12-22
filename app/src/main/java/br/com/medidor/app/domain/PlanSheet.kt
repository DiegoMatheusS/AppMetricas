package br.com.medidor.app.domain

import br.com.medidor.app.domain.SheetPage.Companion.A4_LONG
import br.com.medidor.app.domain.SheetPage.Companion.A4_SHORT
import br.com.medidor.app.domain.SheetPage.Companion.MARGIN
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.ceil

/**
 * One floor drawn on an A4 sheet at a standard scale. Printed at its real size, one centimeter on the ruler is
 * exactly [scale] centimeters of the building.
 */
class PlanSheet private constructor(
    private val project: String, private val floor: PlanFloor, private val schedule: OpeningSchedule, private val date: String,
    private val pixelsPerMeter: Double
) {
    private val walls = floor.walls.map { wall -> PixelSegment(meters(wall.start), meters(wall.end)) }
    private val rooms = PlanRooms.find(floor)
    private val left = walls.minOf { minOf(it.start.x, it.end.x) } - THICKNESS / 2
    private val right = walls.maxOf { maxOf(it.start.x, it.end.x) } + THICKNESS / 2
    private val top = walls.minOf { minOf(it.start.y, it.end.y) } - THICKNESS / 2
    private val bottom = walls.maxOf { maxOf(it.start.y, it.end.y) } + THICKNESS / 2
    private val landscape = scaleFor(A4_LONG, A4_SHORT) < scaleFor(A4_SHORT, A4_LONG)
    private val width = if (landscape) A4_LONG else A4_SHORT
    private val height = if (landscape) A4_SHORT else A4_LONG

    /** The N of 1:N. */
    val scale: Int = scaleFor(width, height)
    private val marks = mutableListOf<SheetMark>()

    val page: SheetPage

    init {
        walls.indices.forEach(::drawWall)
        floor.openings.forEach(::drawOpening)
        walls.indices.forEach(::drawLength)
        rooms.all.forEachIndexed(::drawRoom)
        drawFrame()
        page = SheetPage(width, height, marks.toList())
    }

    private fun scaleFor(width: Double, height: Double): Int {
        val needed = maxOf((right - left) * 1000 / (width - 2 * (MARGIN + LABELS)),
            (bottom - top) * 1000 / (height - 2 * (MARGIN + LABELS) - FOOTER))
        return SCALES.firstOrNull { it >= needed } ?: (ceil(needed / 500).toInt() * 500)
    }

    private fun meters(point: PlanPoint) = floor.pixel(point) * (1 / pixelsPerMeter)

    private fun paper(length: Double) = length * 1000 / scale

    private fun paper(point: PlanPixel) = SheetPoint(
        width / 2 + paper(point.x - (left + right) / 2),
        (height - FOOTER) / 2 + paper(point.y - (top + bottom) / 2)
    )

    /** Four corners of a stretch of wall, with its real thickness. */
    private fun strip(wall: PixelSegment, from: Double, to: Double): List<SheetPoint> {
        val direction = wall.vector.unit() ?: return emptyList()
        val side = direction.normal() * (THICKNESS / 2)
        val a = wall.start + direction * from
        val b = wall.start + direction * to
        return listOf(a + side, b + side, b - side, a - side).map(::paper)
    }

    private fun drawWall(index: Int) {
        val wall = walls[index]
        // At a corner each wall goes on to the outer face of the other, otherwise a notch would show.
        fun extension(end: WallEnd) = if (WallEditing.joinedAt(floor, index, end).size > 1) THICKNESS / 2 else 0.0
        var from = -extension(WallEnd.START)
        val gaps = floor.openings.filter { it.wallIndex == index }.mapNotNull { FloorPlanMath.openingRange(floor, it) }
            .sortedBy { it.start }
        for (gap in gaps) {
            if (gap.start > from) marks += SheetMark.Fill(strip(wall, from, gap.start))
            from = maxOf(from, gap.endInclusive)
        }
        val end = wall.vector.length + extension(WallEnd.END)
        if (end > from) marks += SheetMark.Fill(strip(wall, from, end))
    }

    /** Windows show the glass between the faces of the wall. Doors are a clear passage: the side they open is not known. */
    private fun drawOpening(opening: PlanOpening) {
        val range = FloorPlanMath.openingRange(floor, opening) ?: return
        val wall = walls[opening.wallIndex]
        val direction = wall.vector.unit() ?: return
        val axis = listOf(range.start, range.endInclusive).map { paper(wall.start + direction * it) }
        if (opening.type == OpeningType.WINDOW) {
            marks += SheetMark.Line(strip(wall, range.start, range.endInclusive), .18, closed = true)
            marks += SheetMark.Line(axis, .18)
        } else marks += SheetMark.Line(axis, .18, SheetTone.SOFT, dashed = true)
        val middle = wall.start + direction * ((range.start + range.endInclusive) / 2)
        val code = schedule.code(opening) ?: return
        marks += beside(middle, labelSide(opening.wallIndex) * -1.0, code, CODE_SIZE, wall, bold = true, tone = SheetTone.ACCENT)
    }

    /** Outside the building when the wall has a room on only one side; otherwise above it, or on its left. */
    private fun labelSide(index: Int): PlanPixel {
        val wall = walls[index]
        val side = wall.vector.unit()?.normal() ?: return PlanPixel(0.0, -1.0)
        fun indoors(direction: PlanPixel) =
            floor.pointAt((wall.at(.5) + direction * .3) * pixelsPerMeter)?.let(rooms::at) != null
        val first = if (side.y < -.01 || side.y < .01 && side.x < 0) side else side * -1.0
        return if (indoors(first) && !indoors(first * -1.0)) first * -1.0 else first
    }

    private fun drawLength(index: Int) {
        val wall = walls[index]
        val side = labelSide(index)
        val direction = wall.vector.unit() ?: return
        // Walls that arrive on the same side would run through the text.
        val arrivals = walls.filterIndexed { other, _ -> other != index }.flatMap { listOf(it.start to it.end, it.end to it.start) }
            .filter { (end, far) -> wall.distanceTo(end) <= THICKNESS / 2 && (far - end).dot(side) > THICKNESS }
            .map { (end, _) -> (end - wall.start).dot(direction) }
        val (from, to) = (arrivals + listOf(0.0, wall.vector.length)).sorted().zipWithNext().maxBy { (a, b) -> b - a }
        val text = "${number(wall.vector.length)} m"
        val size = LENGTH_SIZES.firstOrNull { SheetPage.textWidth(text, it) <= paper(to - from) } ?: LENGTH_SIZES.last()
        marks += beside(wall.start + direction * ((from + to) / 2), side, text, size, wall)
    }

    /** A text along a wall, just off its face. */
    private fun beside(point: PlanPixel, side: PlanPixel, text: String, size: Double, wall: PixelSegment,
                       bold: Boolean = false, tone: SheetTone = SheetTone.INK): SheetMark.Caption {
        val place = paper(point)
        val distance = paper(THICKNESS / 2) + size / 2 + LENGTH_GAP
        val degrees = Math.toDegrees(atan2(wall.vector.y, wall.vector.x))
        val upright = if (degrees >= 89.5) degrees - 180 else if (degrees < -90.5) degrees + 180 else degrees
        return SheetMark.Caption(text, SheetPoint(place.x + side.x * distance, place.y + side.y * distance), size, bold, tone,
            angle = upright)
    }

    /** Name and area, smaller when the room is tight. When nothing fits, its number in the table of areas. */
    private fun drawRoom(index: Int, room: PlanRoom) {
        val center = PlanRooms.center(floor, room)
        val (clearWidth, clearHeight) = PlanRooms.clearance(floor, room, center)
        // The lengths written inside the room, beside its walls, need their own space.
        fun clear(pixels: Double) = paper(pixels / pixelsPerMeter - THICKNESS) - 2 * (LENGTH_SIZES.first() + LENGTH_GAP)
        val name = rooms.title(index)
        val area = "${number(room.areaM2)} m²"
        val at = paper(meters(center))
        val size = ROOM_SIZES.firstOrNull { size ->
            maxOf(SheetPage.textWidth(name, size, bold = true), SheetPage.textWidth(area, size * .85)) <= clear(clearWidth) &&
                size * 2.4 <= clear(clearHeight)
        }
        if (size == null) {
            marks += SheetMark.Caption("${index + 1}", at, ROOM_SIZES.last(), bold = true)
            return
        }
        marks += SheetMark.Caption(name, SheetPoint(at.x, at.y - size * .6), size, bold = true)
        marks += SheetMark.Caption(area, SheetPoint(at.x, at.y + size * .6), size * .85)
    }

    private fun drawFrame() {
        val x = MARGIN
        val end = width - MARGIN
        val y = height - MARGIN - FOOTER
        fun box(a: Double, b: Double, c: Double, d: Double) =
            listOf(SheetPoint(a, b), SheetPoint(c, b), SheetPoint(c, d), SheetPoint(a, d))
        fun left(text: String, at: Double, line: Double, size: Double, bold: Boolean = false, tone: SheetTone = SheetTone.INK) {
            marks += SheetMark.Caption(text, SheetPoint(at, y + line), size, bold, tone, SheetAlign.LEFT)
        }
        marks += SheetMark.Line(box(x, MARGIN, end, height - MARGIN), .35, closed = true)
        val columns = listOf(x, x + (end - x) * .44, x + (end - x) * .74)
        marks += SheetMark.Line(listOf(SheetPoint(x, y), SheetPoint(end, y)), .35)
        columns.drop(1).forEach { marks += SheetMark.Line(listOf(SheetPoint(it, y), SheetPoint(it, height - MARGIN)), .2) }

        val (first, second, third) = columns.map { it + 3 }
        left(shortened(project, 4.2, columns[1] - first - 2), first, 5.5, 4.2, bold = true)
        left(shortened(floor.title, 3.4, columns[1] - first - 2), first, 11.5, 3.4)
        left("Pé-direito ${number(floor.wallHeightMeters)} m", first, 17.0, 2.8, tone = SheetTone.SOFT)

        left("Escala 1:$scale", second, 5.5, 4.2, bold = true)
        drawScaleBar(second, y + 11.0, columns[2] - second - 12)
        left("Imprima em tamanho real (100%)", second, 18.0, 2.2, tone = SheetTone.SOFT)

        if (rooms.all.isNotEmpty()) {
            left("Área dos cômodos", third, 5.0, 2.8, tone = SheetTone.SOFT)
            left("${number(rooms.totalM2)} m²", third, 10.5, 4.2, bold = true)
        }
        left(date, third, 17.0, 2.8, tone = SheetTone.SOFT)
        marks += SheetMark.Caption(ReportContent.NOTICE, SheetPoint(MARGIN, height - MARGIN / 2), 2.4, tone = SheetTone.SOFT,
            align = SheetAlign.LEFT)
    }

    /** Still tells the size when the sheet is printed or shown at another size. */
    private fun drawScaleBar(x: Double, y: Double, room: Double) {
        val length = BARS.lastOrNull { paper(it) <= room } ?: return
        val step = paper(length) / 4
        repeat(4) { index ->
            val a = x + index * step
            val corners = listOf(SheetPoint(a, y), SheetPoint(a + step, y), SheetPoint(a + step, y + 1.4), SheetPoint(a, y + 1.4))
            if (index % 2 == 0) marks += SheetMark.Fill(corners)
            marks += SheetMark.Line(corners, .15, closed = true)
        }
        marks += SheetMark.Caption("${number(length).removeSuffix(",00")} m", SheetPoint(x + 4 * step + 1.2, y + .7), 2.4,
            align = SheetAlign.LEFT)
    }

    private fun shortened(text: String, size: Double, room: Double): String {
        val limit = (room / SheetPage.textWidth("x", size, bold = true)).toInt()
        return if (text.length <= limit) text else text.take(limit - 1).trimEnd() + "…"
    }

    companion object {
        private const val THICKNESS = Architect3dGeometry.WALL_THICKNESS

        /** Space around the building for the lengths, and at the bottom for the title block. */
        private const val LABELS = 7.0
        private const val FOOTER = 22.0
        private const val CODE_SIZE = 2.3
        private const val LENGTH_GAP = .8
        private val LENGTH_SIZES = listOf(2.7, 2.2, 1.8)
        private val ROOM_SIZES = listOf(3.4, 2.8, 2.2)
        private val SCALES = listOf(20, 25, 50, 75, 100, 125, 150, 200, 250, 500, 750, 1000)
        private val BARS = listOf(.5, 1.0, 2.0, 4.0, 5.0, 10.0, 20.0, 40.0, 50.0)

        /** Null while there is nothing to draw at a known scale. */
        fun of(project: String, floor: PlanFloor, schedule: OpeningSchedule, date: String): PlanSheet? {
            val scale = FloorPlanMath.pixelsPerMeter(floor) ?: return null
            return if (floor.walls.isEmpty()) null else PlanSheet(project, floor, schedule, date, scale)
        }

        private fun number(value: Double) = String.format(Locale.forLanguageTag("pt-BR"), "%.2f", value)
    }
}
