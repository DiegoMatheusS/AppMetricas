package br.com.medidor.app.domain

import br.com.medidor.app.data.MeasurementRecord
import java.util.Locale

/** Pages of the PDF reports, independent of Android, so they can be tested. */
object ReportContent {
    const val NOTICE = "Medidas estimadas. Este documento não é laudo técnico nem projeto executivo."

    private fun number(value: Double) = String.format(Locale.forLanguageTag("pt-BR"), "%.2f", value)

    fun measurements(records: List<MeasurementRecord>): List<SheetPage> {
        val report = ReportPages("Relatório de medições", "Registros salvos neste aparelho: ${records.size}")
        if (records.isEmpty()) report.text("Nenhuma medição registrada.")
        records.forEachIndexed { index, record ->
            report.heading("${index + 1}. ${record.title}")
            report.text(record.createdAt, SheetTone.SOFT, keepWithNext = true)
            report.text(record.details)
        }
        return SheetPage.numbered(report.pages())
    }

    /** A drawing for each floor that can be drawn, followed by the tables of areas and openings. */
    fun architect(title: String, plan: ArchitectPlan, date: String): List<SheetPage> {
        val schedule = OpeningSchedule(plan)
        val drawings = plan.floors.mapNotNull { PlanSheet.of(title, it, schedule, date)?.page }
        val report = ReportPages(title, "Quadros do projeto · $date")
        plan.floors.forEach { floor -> report.floor(floor) }
        val rectangles = plan.floors.mapNotNull(StoreyFit::rectangle)
        if (rectangles.size > 1) {
            report.heading("Área dos andares")
            report.text("Soma dos retângulos dos ${rectangles.size} andares: ${number(rectangles.sumOf { it.areaM2 })} m². " +
                "Soma dos cômodos fechados: ${number(plan.floors.sumOf { PlanRooms.find(it).totalM2 })} m².")
        }
        if (schedule.rows.isNotEmpty()) {
            report.heading("Portas e janelas do projeto")
            fun meters(centimeters: Int) = "${number(centimeters / 100.0)} m"
            report.table(OPENING_COLUMNS, listOf("Código", "Tipo", "Largura", "Altura", "Peitoril", "Quantidade"),
                schedule.rows.map { (code, kind, count) -> listOf(code, kind.type.label, meters(kind.width), meters(kind.height),
                    if (kind.type == OpeningType.DOOR) "" else meters(kind.sill), "$count") })
        }
        return SheetPage.numbered(drawings + report.pages())
    }

    private fun ReportPages.floor(floor: PlanFloor) {
        heading(floor.title)
        if (!floor.calibrated) {
            text("Escala pendente: as medidas deste andar ainda não estão disponíveis.")
            return
        }
        text("Paredes: ${floor.walls.size}, com ${number(FloorPlanMath.totalWallMeters(floor) ?: 0.0)} m no total. " +
            "Pé-direito: ${number(floor.wallHeightMeters)} m.")
        if (floor.offsetXMeters != 0.0 || floor.offsetYMeters != 0.0 || floor.rotationDegrees != 0.0)
            text("Posição sobre o primeiro andar: ${number(floor.offsetXMeters)} m para a direita, " +
                "${number(floor.offsetYMeters)} m para baixo, giro de ${number(floor.rotationDegrees)}°.")
        StoreyFit.rectangle(floor)?.let {
            text("Retângulo total: ${number(it.width)} × ${number(it.depth)} m, com ${number(it.areaM2)} m².")
        }
        val rooms = PlanRooms.find(floor)
        if (rooms.all.isEmpty()) return
        table(ROOM_COLUMNS, listOf("Nº", "Cômodo", "Área", "Perímetro"),
            rooms.all.mapIndexed { index, room ->
                listOf("${index + 1}", rooms.title(index), "${number(room.areaM2)} m²", "${number(room.perimeterMeters)} m")
            },
            total = listOf("", "Total", "${number(rooms.totalM2)} m²", ""))
        text("Área medida pelas linhas das paredes, sem descontar a espessura.", SheetTone.SOFT)
    }

    /** Where each column starts, as a fraction of the width of the page. */
    private val ROOM_COLUMNS = listOf(0.0, .08, .6, .8)
    private val OPENING_COLUMNS = listOf(0.0, .14, .32, .48, .64, .82)
}

/** Text and tables that flow from one A4 page to the next. */
class ReportPages(private val title: String, private val subtitle: String) {
    /** [header] is the row to repeat when the table goes on to another page. */
    private class Block(
        val height: Double, val keepWithNext: Boolean = false, val header: Block? = null, val marks: (Double) -> List<SheetMark>
    )

    private val blocks = mutableListOf<Block>()

    fun heading(text: String) = wrapped(text, 4.0, bold = true).forEachIndexed { index, line ->
        val above = if (index == 0) 5.0 else 0.0
        blocks += Block(above + 6.0, keepWithNext = true) { y -> listOf(caption(line, LEFT, y + above + 3, 4.0, bold = true)) }
    }

    fun text(text: String, tone: SheetTone = SheetTone.INK, keepWithNext: Boolean = false) = wrapped(text, TEXT).forEach { line ->
        blocks += Block(5.2, keepWithNext) { y -> listOf(caption(line, LEFT, y + 2.6, TEXT, tone = tone)) }
    }

    /** Rows of one table; the first is its header, and [total] adds a last one in bold. */
    fun table(columns: List<Double>, header: List<String>, rows: List<List<String>>, total: List<String>? = null) {
        val first = row(columns, header, bold = true, header = null)
        blocks += first
        rows.forEach { blocks += row(columns, it, bold = false, header = first) }
        total?.let { blocks += row(columns, it, bold = true, header = first) }
    }

    private fun row(columns: List<Double>, cells: List<String>, bold: Boolean, header: Block?) =
        Block(6.4, keepWithNext = header == null, header = header) { y ->
            cells.mapIndexed { index, cell ->
                val next = columns.getOrNull(index + 1) ?: 1.0
                val limit = ((next - columns[index]) * WIDTH / SheetPage.textWidth("x", TEXT, bold)).toInt().coerceAtLeast(2)
                caption(if (cell.length <= limit) cell else cell.take(limit - 1).trimEnd() + "…",
                    LEFT + columns[index] * WIDTH, y + 3.2, TEXT, bold)
            } + SheetMark.Line(listOf(SheetPoint(LEFT, y + 6.4), SheetPoint(LEFT + WIDTH, y + 6.4)), .15, SheetTone.FAINT)
        }

    fun pages(): List<SheetPage> {
        val pages = mutableListOf<List<SheetMark>>()
        var marks = frame()
        var y = TOP
        blocks.forEachIndexed { index, block ->
            // A heading alone at the end of a page belongs to the next one.
            val rest = blocks.subList(index, blocks.size)
            val tied = rest.asSequence().takeWhile { it.keepWithNext }.sumOf { it.height }
            val together = tied + (rest.firstOrNull { !it.keepWithNext }?.height ?: 0.0)
            if (y > TOP && y + minOf(together, BOTTOM - TOP) > BOTTOM) {
                pages += marks
                marks = frame()
                y = TOP
                block.header?.let { marks = marks + it.marks(y); y += it.height }
            }
            marks = marks + block.marks(y)
            y += block.height
        }
        pages += marks
        return pages.map { SheetPage(SheetPage.A4_SHORT, SheetPage.A4_LONG, it) }
    }

    private fun frame(): List<SheetMark> = listOf(
        caption(wrapped(title, 5.0, bold = true).firstOrNull().orEmpty(), LEFT, 17.0, 5.0, bold = true),
        caption(subtitle, LEFT, 23.5, 3.0, tone = SheetTone.SOFT),
        SheetMark.Line(listOf(SheetPoint(LEFT, 28.0), SheetPoint(LEFT + WIDTH, 28.0)), .4, SheetTone.ACCENT),
        SheetMark.Caption(ReportContent.NOTICE, SheetPoint(SheetPage.MARGIN, SheetPage.A4_LONG - SheetPage.MARGIN / 2), 2.4,
            tone = SheetTone.SOFT, align = SheetAlign.LEFT)
    )

    private fun caption(text: String, x: Double, y: Double, size: Double, bold: Boolean = false, tone: SheetTone = SheetTone.INK) =
        SheetMark.Caption(text, SheetPoint(x, y), size, bold, tone, SheetAlign.LEFT)

    private fun wrapped(text: String, size: Double, bold: Boolean = false) =
        wrap(text, (WIDTH / SheetPage.textWidth("x", size, bold)).toInt())

    companion object {
        private const val LEFT = 15.0
        private const val WIDTH = SheetPage.A4_SHORT - 2 * LEFT
        private const val TOP = 31.0
        private const val BOTTOM = SheetPage.A4_LONG - 15
        private const val TEXT = 3.3

        /** Breaks between words; a word longer than the line is cut, so that nothing is lost. */
        fun wrap(text: String, limit: Int): List<String> {
            require(limit >= 12)
            val output = mutableListOf<String>()
            var current = ""
            for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }.flatMap { it.chunked(limit) }) {
                if (current.isNotEmpty() && current.length + 1 + word.length > limit) { output += current; current = "" }
                current = if (current.isEmpty()) word else "$current $word"
            }
            return if (current.isEmpty() && output.isNotEmpty()) output else output + current
        }
    }
}
