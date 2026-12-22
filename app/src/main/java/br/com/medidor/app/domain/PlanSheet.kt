package br.com.medidor.app.domain

import br.com.medidor.app.domain.PlanDrawing.Companion.number
import br.com.medidor.app.domain.SheetPage.Companion.A4_LONG
import br.com.medidor.app.domain.SheetPage.Companion.A4_SHORT
import br.com.medidor.app.domain.SheetPage.Companion.MARGIN
import kotlin.math.ceil

/**
 * One floor drawn on an A4 sheet at a standard scale. Printed at its real size, one centimeter on the ruler is
 * exactly [scale] centimeters of the building.
 */
class PlanSheet private constructor(
    private val project: String, private val floor: PlanFloor, schedule: OpeningSchedule, private val date: String,
    pixelsPerMeter: Double
) {
    private val footprint = WallFootprint(floor, pixelsPerMeter)
    private val buildingWidth = footprint.right - footprint.left
    private val buildingHeight = footprint.bottom - footprint.top

    /** The N of 1:N. */
    val scale: Int = scaleOf(footprint)
    private val landscape = scaleFor(footprint, A4_SHORT, A4_LONG) > scale
    private val width = if (landscape) A4_LONG else A4_SHORT
    private val height = if (landscape) A4_SHORT else A4_LONG
    private val drawing = PlanDrawing(floor, footprint, schedule, pixelsPerMeter, scale, origin = SheetPoint(
        (width - paper(buildingWidth)) / 2, (height - FOOTER - paper(buildingHeight)) / 2), numberSmallRooms = true)
    private val rooms = drawing.rooms
    private val marks = (drawing.walls + drawing.layers.values.flatten()).toMutableList()

    val page: SheetPage

    init {
        drawFrame()
        page = SheetPage(width, height, marks.toList())
    }

    private fun paper(length: Double) = length * 1000 / scale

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
        /** Space around the building for the lengths, and at the bottom for the title block. */
        private const val LABELS = 7.0
        private const val FOOTER = 22.0
        private val SCALES = listOf(20, 25, 50, 75, 100, 125, 150, 200, 250, 500, 750, 1000)
        private val BARS = listOf(.5, 1.0, 2.0, 4.0, 5.0, 10.0, 20.0, 40.0, 50.0)

        /** Null while there is nothing to draw at a known scale. */
        fun of(project: String, floor: PlanFloor, schedule: OpeningSchedule, date: String): PlanSheet? {
            val scale = FloorPlanMath.pixelsPerMeter(floor) ?: return null
            return if (floor.walls.isEmpty()) null else PlanSheet(project, floor, schedule, date, scale)
        }

        /** The largest standard scale at which the building fits the sheet, standing or lying down. */
        internal fun scaleOf(footprint: WallFootprint): Int =
            minOf(scaleFor(footprint, A4_SHORT, A4_LONG), scaleFor(footprint, A4_LONG, A4_SHORT))

        private fun scaleFor(footprint: WallFootprint, width: Double, height: Double): Int {
            val needed = maxOf((footprint.right - footprint.left) * 1000 / (width - 2 * (MARGIN + LABELS)),
                (footprint.bottom - footprint.top) * 1000 / (height - 2 * (MARGIN + LABELS) - FOOTER))
            return SCALES.firstOrNull { it >= needed } ?: (ceil(needed / 500).toInt() * 500)
        }
    }
}
