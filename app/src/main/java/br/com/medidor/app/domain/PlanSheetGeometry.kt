package br.com.medidor.app.domain

import kotlin.math.atan2
import kotlin.math.hypot

/** Standard paper formats, portrait. */
enum class SheetFormat(val label: String, val shortCm: Double, val longCm: Double) {
    A4("A4", 21.0, 29.7), A3("A3", 29.7, 42.0), A2("A2", 42.0, 59.4),
    A1("A1", 59.4, 84.1), LETTER("Carta", 21.59, 27.94)
}

data class SheetSize(val widthCm: Double, val heightCm: Double)

/** Pure geometry behind the plan scanner: corner order, paper orientation and printed scale. */
object PlanSheetGeometry {
    /** Used when no sheet is found, so that the person can drag the corners. */
    val defaultCorners = listOf(PlanPoint(.08f, .08f), PlanPoint(.92f, .08f),
        PlanPoint(.92f, .92f), PlanPoint(.08f, .92f))

    /** Clockwise on screen, starting at the upper-left corner. */
    fun order(corners: List<PlanPoint>, imageWidth: Int, imageHeight: Int): List<PlanPoint> {
        require(corners.size == 4 && imageWidth > 0 && imageHeight > 0)
        val centerX = corners.map { it.x.toDouble() }.average()
        val centerY = corners.map { it.y.toDouble() }.average()
        val clockwise = corners.sortedBy {
            atan2((it.y - centerY) * imageHeight, (it.x - centerX) * imageWidth)
        }
        val first = clockwise.indices.minBy {
            clockwise[it].x.toDouble() * imageWidth + clockwise[it].y.toDouble() * imageHeight
        }
        return List(4) { clockwise[(first + it) % 4] }
    }

    /** Moves one corner by a fraction of the photo, without leaving it. */
    fun moveCorner(corners: List<PlanPoint>, index: Int, dx: Float, dy: Float): List<PlanPoint> =
        corners.mapIndexed { position, point ->
            if (position != index) point
            else PlanPoint((point.x + dx).coerceIn(0f, 1f), (point.y + dy).coerceIn(0f, 1f))
        }

    /** The visible proportions decide whether the sheet is portrait or landscape. */
    fun orientedSize(format: SheetFormat, corners: List<PlanPoint>, imageWidth: Int, imageHeight: Int): SheetSize {
        require(corners.size == 4)
        fun side(a: PlanPoint, b: PlanPoint) =
            hypot((a.x - b.x).toDouble() * imageWidth, (a.y - b.y).toDouble() * imageHeight)
        val width = side(corners[0], corners[1]) + side(corners[3], corners[2])
        val height = side(corners[1], corners[2]) + side(corners[0], corners[3])
        return if (width > height) SheetSize(format.longCm, format.shortCm)
        else SheetSize(format.shortCm, format.longCm)
    }

    /**
     * A new image invalidates every mark made on the previous one. When the printed
     * scale (1:N) of a cropped sheet is known, the sheet width itself calibrates it.
     */
    fun replaceImage(floor: PlanFloor, imageFile: String, width: Int, height: Int,
                     sheet: SheetSize? = null, printedScale: Int? = null): PlanFloor {
        val meters = if (sheet != null && printedScale != null && printedScale > 0)
            sheet.widthCm / 100 * printedScale else null
        return floor.copy(
            imageFile = imageFile, imageWidth = width, imageHeight = height,
            sheetWidthCm = sheet?.widthCm, scaleEstimated = false,
            knownMeters = meters ?: floor.knownMeters,
            referenceStart = meters?.let { PlanPoint(0f, 0f) },
            referenceEnd = meters?.let { PlanPoint(1f, 0f) },
            walls = emptyList(), openings = emptyList(),
            alignmentPoint = null, secondAlignmentPoint = null, roomNames = emptyList()
        )
    }
}
