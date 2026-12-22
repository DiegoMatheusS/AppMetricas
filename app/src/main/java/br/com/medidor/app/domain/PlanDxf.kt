package br.com.medidor.app.domain

import br.com.medidor.app.domain.PlanDrawing.Companion.number
import java.io.Writer
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The project as a drawing for CAD programs, in the format of AutoCAD R12, which all of them open.
 * One unit is one meter. The floors are side by side and each kind of thing has its own layer.
 */
object PlanDxf {
    /** The wall lines as they were measured, one for each wall. The other layers show how the walls look. */
    const val WALL_LINES = "PAREDES_EIXO"

    /** R12 has no field for the unit, so a comment tells it to whoever opens the file as text, and to this app. */
    const val METERS_NOTE = "1 unidade = 1 metro"

    /** The encoding declared in the header; the format is older than Unicode. */
    val CHARSET: Charset = Charset.forName("windows-1252")

    fun canExport(plan: ArchitectPlan): Boolean = plan.floors.any { it.calibrated && it.walls.isNotEmpty() }

    /** Returns how many floors were drawn. */
    fun write(title: String, plan: ArchitectPlan, date: String, writer: Writer): Int {
        require(canExport(plan)) { "Defina a escala e desenhe as paredes de pelo menos um andar." }
        val floors = plan.floors.filter { it.walls.isNotEmpty() }.mapNotNull { floor ->
            FloorPlanMath.pixelsPerMeter(floor)?.let { Floor(floor, it, WallFootprint(floor, it)) }
        }
        val schedule = OpeningSchedule(plan)
        // The same height of text in the whole drawing, right for printing the largest floor on an A4 sheet.
        val scale = floors.maxOf { PlanSheet.scaleOf(it.footprint) }
        val drawing = DxfEntities()
        var x = 0.0
        floors.forEachIndexed { index, floor ->
            val notes = if (index == 0) listOf("$title · $date · $METERS_NOTE", ReportContent.NOTICE) else emptyList()
            x += drawing.floor(floor, schedule, scale, x, notes) + SPACING * scale / 1000
        }
        drawing.write(writer)
        writer.flush()
        return floors.size
    }

    private class Floor(val plan: PlanFloor, val pixelsPerMeter: Double, val footprint: WallFootprint)

    /** Draws a floor with its lower-left corner at ([x], 0) and returns its width. */
    private fun DxfEntities.floor(floor: Floor, schedule: OpeningSchedule, scale: Int, x: Double, notes: List<String>): Double {
        val shape = floor.footprint
        val height = shape.bottom - shape.top
        // In CAD y grows upwards.
        fun place(point: PlanPixel) = PlanPixel(x + point.x - shape.left, shape.bottom - point.y)
        fun place(point: SheetPoint) = PlanPixel(x + point.x * scale / 1000, height - point.y * scale / 1000)
        fun line(layer: DxfLayer, segment: PixelSegment) = line(layer, place(segment.start), place(segment.end))

        shape.outline().forEach { line(DxfLayer.WALLS, it) }
        shape.axes.filter { it.vector.length > 0 }.forEach { line(DxfLayer.WALL_LINES, it) }
        val drawing = PlanDrawing(floor.plan, shape, schedule, floor.pixelsPerMeter, scale, SheetPoint(0.0, 0.0),
            numberSmallRooms = false)
        drawing.layers.forEach { (kind, marks) ->
            val layer = when (kind) {
                PlanLayer.DOORS -> DxfLayer.DOORS
                PlanLayer.WINDOWS -> DxfLayer.WINDOWS
                PlanLayer.LENGTHS -> DxfLayer.LENGTHS
                PlanLayer.ROOMS -> DxfLayer.ROOMS
            }
            marks.forEach { mark -> when (mark) {
                is SheetMark.Line -> (mark.points + if (mark.closed) listOf(mark.points.first()) else emptyList())
                    .zipWithNext { a, b -> line(layer, place(a), place(b), if (mark.dashed) DxfStroke.DASHED else layer.stroke) }
                is SheetMark.Caption -> text(layer, mark.text, place(mark.at), mark.size * scale / 1000, -mark.angle)
                is SheetMark.Fill -> Unit
            } }
        }
        val rooms = drawing.rooms
        val summary = "Pé-direito ${number(floor.plan.wallHeightMeters)} m" +
            if (rooms.all.isEmpty()) "" else " · Área dos cômodos ${number(rooms.totalM2)} m²"
        var below = TITLE_GAP
        for ((text, size) in listOf(floor.plan.title to TITLE_SIZE, summary to NOTE_SIZE) + notes.map { it to NOTE_SIZE }) {
            text(DxfLayer.TITLES, text, PlanPixel(x, -(below + size / 2) * scale / 1000), size * scale / 1000, centered = false)
            below += size * 1.6
        }
        return shape.right - shape.left
    }

    /** Millimeters on paper, like the sizes in the drawing. */
    private const val SPACING = 40.0
    private const val TITLE_GAP = 10.0
    private const val TITLE_SIZE = 5.0
    private const val NOTE_SIZE = 2.8
}

/** Names in the 1990s format: plain capital letters. Colors are numbers of the AutoCAD palette. */
private enum class DxfLayer(val label: String, val color: Int, val stroke: DxfStroke = DxfStroke.CONTINUOUS) {
    WALLS("PAREDES", 7), WALL_LINES(PlanDxf.WALL_LINES, 1, DxfStroke.CENTER), DOORS("PORTAS", 3),
    WINDOWS("JANELAS", 4), LENGTHS("MEDIDAS", 8), ROOMS("COMODOS", 5), TITLES("TITULOS", 7)
}

/** Lengths in meters of the dashes and, negative, of the gaps. */
private enum class DxfStroke(val pattern: List<Double>) {
    CONTINUOUS(emptyList()), DASHED(listOf(.1, -.06)), CENTER(listOf(.3, -.06, .06, -.06))
}

/** Collects what is drawn, since the header has to tell the size of the drawing before listing it. */
private class DxfEntities {
    private val body = StringBuilder()
    private var left = Double.MAX_VALUE
    private var bottom = Double.MAX_VALUE
    private var right = -Double.MAX_VALUE
    private var top = -Double.MAX_VALUE

    fun line(layer: DxfLayer, from: PlanPixel, to: PlanPixel, stroke: DxfStroke = layer.stroke) {
        body.group(0, "LINE").group(8, layer.label)
        if (stroke != layer.stroke) body.group(6, stroke.name)
        body.point(0, from).point(1, to)
        reach(from)
        reach(to)
    }

    /** [at] is halfway up the text, in its middle or on its left; [size] is that of the font, larger than its capitals. */
    fun text(layer: DxfLayer, text: String, at: PlanPixel, size: Double, degrees: Double = 0.0, centered: Boolean = true) {
        body.group(0, "TEXT").group(8, layer.label).point(0, at).number(40, size * CAPITALS).group(1, encoded(text))
            .number(50, (degrees + 360) % 360).group(7, "STANDARD").group(72, if (centered) 1 else 0).point(1, at).group(73, 2)
        val radians = Math.toRadians(degrees)
        val along = PlanPixel(cos(radians), sin(radians)) * SheetPage.textWidth(text, size)
        val up = along.normal().unit()?.let { it * (size / 2) } ?: return
        val start = if (centered) at - along * .5 else at
        for (corner in listOf(start, start + along)) { reach(corner + up); reach(corner - up) }
    }

    private fun reach(point: PlanPixel) {
        left = minOf(left, point.x)
        right = maxOf(right, point.x)
        bottom = minOf(bottom, point.y)
        top = maxOf(top, point.y)
    }

    fun write(writer: Writer) {
        val out = StringBuilder()
        out.group(999, "Medidor: ${PlanDxf.METERS_NOTE}")
        out.section("HEADER") {
            group(9, "\$ACADVER").group(1, "AC1009")
            group(9, "\$DWGCODEPAGE").group(3, "ANSI_1252")
            group(9, "\$EXTMIN").point(0, PlanPixel(left, bottom))
            group(9, "\$EXTMAX").point(0, PlanPixel(right, top))
            group(9, "\$LUNITS").group(70, 2)
            group(9, "\$LUPREC").group(70, 2)
        }
        out.section("TABLES") {
            table("VPORT", 1) { view() }
            table("LTYPE", DxfStroke.entries.size) {
                DxfStroke.entries.forEach { stroke ->
                    group(0, "LTYPE").group(2, stroke.name).group(70, 0).group(3, "").group(72, 65)
                    group(73, stroke.pattern.size).number(40, stroke.pattern.sumOf { abs(it) })
                    stroke.pattern.forEach { number(49, it) }
                }
            }
            table("LAYER", DxfLayer.entries.size) {
                DxfLayer.entries.forEach { layer ->
                    group(0, "LAYER").group(2, layer.label).group(70, 0).group(62, layer.color).group(6, layer.stroke.name)
                }
            }
            table("STYLE", 1) {
                group(0, "STYLE").group(2, "STANDARD").group(70, 0).number(40, 0.0).number(41, 1.0).number(50, 0.0)
                group(71, 0).number(42, .2).group(3, "arial.ttf").group(4, "")
            }
        }
        out.section("ENTITIES") { append(body) }
        out.group(0, "EOF")
        writer.append(out)
    }

    /** Opens the file with the whole drawing in sight. */
    private fun StringBuilder.view() {
        val height = max(top - bottom, (right - left) / SCREEN)
        group(0, "VPORT").group(2, "*ACTIVE").group(70, 0)
        point(0, PlanPixel(0.0, 0.0), flat = true).point(1, PlanPixel(1.0, 1.0), flat = true)
        point(2, PlanPixel((left + right) / 2, (bottom + top) / 2), flat = true)
        point(3, PlanPixel(0.0, 0.0), flat = true).point(4, PlanPixel(1.0, 1.0), flat = true)
        point(5, PlanPixel(1.0, 1.0), flat = true)
        number(16, 0.0).number(26, 0.0).number(36, 1.0).number(17, 0.0).number(27, 0.0).number(37, 0.0)
        number(40, height * 1.05).number(41, SCREEN).number(42, 50.0).number(43, 0.0).number(44, 0.0)
        number(50, 0.0).number(51, 0.0)
        for ((code, value) in listOf(71 to 0, 72 to 1000, 73 to 1, 74 to 1, 75 to 0, 76 to 0, 77 to 0, 78 to 0)) group(code, value)
    }

    private companion object {
        /** Height of the capital letters, which is what CAD calls the height of a text. */
        const val CAPITALS = .72
        const val SCREEN = 1.6

        fun StringBuilder.group(code: Int, value: Any): StringBuilder = append(code).append("\r\n").append(value).append("\r\n")

        /** Tenths of a millimeter are far finer than the measurements. */
        fun StringBuilder.number(code: Int, value: Double) =
            group(code, String.format(Locale.ROOT, "%.4f", value).let { if (it == "-0.0000") "0.0000" else it })

        /** [index] tells the points of one entity apart: codes 10 and 20, 11 and 21... */
        fun StringBuilder.point(index: Int, point: PlanPixel, flat: Boolean = false): StringBuilder {
            number(10 + index, point.x).number(20 + index, point.y)
            return if (flat) this else number(30 + index, 0.0)
        }

        fun StringBuilder.section(name: String, content: StringBuilder.() -> Unit) {
            group(0, "SECTION").group(2, name)
            content()
            group(0, "ENDSEC")
        }

        fun StringBuilder.table(name: String, size: Int, content: StringBuilder.() -> Unit) {
            group(0, "TABLE").group(2, name).group(70, size)
            content()
            group(0, "ENDTAB")
        }

        /** One line, with the characters that the old encoding lacks written by their number, and without emoji. */
        fun encoded(text: String): String {
            val encoder = PlanDxf.CHARSET.newEncoder()
            return text.filterNot { it.isSurrogate() }.map { if (it.isISOControl()) ' ' else it }.joinToString("") {
                if (encoder.canEncode(it)) "$it" else String.format(Locale.ROOT, "\\U+%04X", it.code)
            }.trim()
        }
    }
}
