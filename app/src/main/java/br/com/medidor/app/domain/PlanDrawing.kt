package br.com.medidor.app.domain

import java.util.Locale
import kotlin.math.atan2

/** What a part of the drawing shows. In a CAD file each one is a layer. */
enum class PlanLayer { DOORS, WINDOWS, LENGTHS, ROOMS }

/**
 * Symbols and texts of one floor at 1:[scale], in millimeters of paper, shared by the PDF and the CAD file.
 * The upper-left corner of the building is at [origin].
 */
internal class PlanDrawing(
    private val floor: PlanFloor, private val footprint: WallFootprint, private val schedule: OpeningSchedule,
    private val pixelsPerMeter: Double, private val scale: Int, private val origin: SheetPoint,
    /** On paper, a room too small for its name gets its number in the table of areas. */
    private val numberSmallRooms: Boolean
) {
    val rooms: PlanRooms = PlanRooms.find(floor)
    val layers: Map<PlanLayer, List<SheetMark>>
    val walls: List<SheetMark> = footprint.pieces.map { piece -> SheetMark.Fill(piece.map(::paper)) }

    init {
        val openings = footprint.openings.groupBy({ it.opening.type }, ::drawOpening)
        layers = mapOf(
            PlanLayer.DOORS to openings[OpeningType.DOOR].orEmpty().flatten(),
            PlanLayer.WINDOWS to openings[OpeningType.WINDOW].orEmpty().flatten(),
            PlanLayer.LENGTHS to footprint.axes.indices.mapNotNull(::drawLength),
            PlanLayer.ROOMS to rooms.all.flatMapIndexed(::drawRoom)
        )
    }

    private fun paper(length: Double) = length * 1000 / scale
    private fun paper(point: PlanPixel) =
        SheetPoint(origin.x + paper(point.x - footprint.left), origin.y + paper(point.y - footprint.top))

    /** Windows show the glass between the faces of the wall, and doors their leaf open, when it is known how they open. */
    private fun drawOpening(shape: OpeningFootprint): List<SheetMark> {
        val axis = listOf(paper(shape.axis.start), paper(shape.axis.end))
        val symbol = if (shape.opening.type == OpeningType.WINDOW) listOf(
            SheetMark.Line(shape.corners.map(::paper), .18, closed = true), SheetMark.Line(axis, .18)
        ) else listOf(SheetMark.Line(axis, .18, SheetTone.SOFT, dashed = true)) +
            shape.leaves.map { SheetMark.Line(it.map(::paper), .18) }
        val code = schedule.code(shape.opening) ?: return symbol
        val index = shape.opening.wallIndex
        return symbol + beside(shape.axis.at(.5), labelSide(index) * -1.0, code, CODE_SIZE, footprint.axes[index],
            bold = true, tone = SheetTone.ACCENT)
    }

    /** Outside the building when the wall has a room on only one side; otherwise above it, or on its left. */
    private fun labelSide(index: Int): PlanPixel {
        val wall = footprint.axes[index]
        val side = wall.vector.unit()?.normal() ?: return PlanPixel(0.0, -1.0)
        fun indoors(direction: PlanPixel) =
            floor.pointAt((wall.at(.5) + direction * .3) * pixelsPerMeter)?.let(rooms::at) != null
        val first = if (side.y < -.01 || side.y < .01 && side.x < 0) side else side * -1.0
        return if (indoors(first) && !indoors(first * -1.0)) first * -1.0 else first
    }

    private fun drawLength(index: Int): SheetMark? {
        val walls = footprint.axes
        val wall = walls[index]
        val side = labelSide(index)
        val direction = wall.vector.unit() ?: return null
        // Walls that arrive on the same side would run through the text.
        val arrivals = walls.filterIndexed { other, _ -> other != index }.flatMap { listOf(it.start to it.end, it.end to it.start) }
            .filter { (end, far) -> wall.distanceTo(end) <= THICKNESS / 2 && (far - end).dot(side) > THICKNESS }
            .map { (end, _) -> (end - wall.start).dot(direction) }
        val (from, to) = (arrivals + listOf(0.0, wall.vector.length)).sorted().zipWithNext().maxBy { (a, b) -> b - a }
        val text = "${number(wall.vector.length)} m"
        val size = LENGTH_SIZES.firstOrNull { SheetPage.textWidth(text, it) <= paper(to - from) } ?: LENGTH_SIZES.last()
        return beside(wall.start + direction * ((from + to) / 2), side, text, size, wall)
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

    /** Name and area, smaller when the room is tight. */
    private fun drawRoom(index: Int, room: PlanRoom): List<SheetMark> {
        val center = PlanRooms.center(floor, room)
        val (clearWidth, clearHeight) = PlanRooms.clearance(floor, room, center)
        // The lengths written inside the room, beside its walls, need their own space.
        fun clear(pixels: Double) = paper(pixels / pixelsPerMeter - THICKNESS) - 2 * (LENGTH_SIZES.first() + LENGTH_GAP)
        val name = rooms.title(index)
        val area = "${number(room.areaM2)} m²"
        val at = paper(floor.pixel(center) * (1 / pixelsPerMeter))
        val fitting = ROOM_SIZES.firstOrNull { size ->
            maxOf(SheetPage.textWidth(name, size, bold = true), SheetPage.textWidth(area, size * .85)) <= clear(clearWidth) &&
                size * 2.4 <= clear(clearHeight)
        }
        val size = fitting ?: ROOM_SIZES.last()
        if (fitting == null && numberSmallRooms) return listOf(SheetMark.Caption("${index + 1}", at, size, bold = true))
        return listOf(
            SheetMark.Caption(name, SheetPoint(at.x, at.y - size * .6), size, bold = true),
            SheetMark.Caption(area, SheetPoint(at.x, at.y + size * .6), size * .85)
        )
    }

    companion object {
        private const val THICKNESS = WallFootprint.THICKNESS
        private const val CODE_SIZE = 2.3
        private const val LENGTH_GAP = .8
        private val LENGTH_SIZES = listOf(2.7, 2.2, 1.8)
        private val ROOM_SIZES = listOf(3.4, 2.8, 2.2)

        fun number(value: Double): String = String.format(Locale.forLanguageTag("pt-BR"), "%.2f", value)
    }
}
