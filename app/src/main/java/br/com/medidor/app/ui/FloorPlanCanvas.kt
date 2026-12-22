package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanOpening
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanRoom
import br.com.medidor.app.domain.PlanRooms
import br.com.medidor.app.domain.WallEnd
import br.com.medidor.app.domain.at
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.min

internal fun formatMeters(meters: Double): String = String.format(Locale("pt", "BR"), "%.2f", meters)

/** A touch on the plan; [tolerance] is how far it may be off, in image pixels at the current zoom. */
internal data class PlanTouch(val point: PlanPoint, val tolerance: Double)

/** Wall being edited. Its ends can be dragged when [onDrag] is present. */
internal class WallHandles(
    val wall: Int,
    val fixed: WallEnd,
    val guides: List<Pair<PlanPoint, PlanPoint>> = emptyList(),
    val onDrag: ((WallEnd, PlanTouch) -> Unit)? = null,
    val onDrop: () -> Unit = {},
    val onCancel: () -> Unit = {}
)

/** Closed rooms of the plan, with the names and areas written inside them. */
internal class RoomLayer(private val floor: PlanFloor, val rooms: PlanRooms, val selected: PlanRoom?) {
    class Label(val room: PlanRoom, val at: PlanPoint, val width: Double, val height: Double)

    /** Free space around each label, in image pixels. */
    val labels: List<Label> = rooms.all.map { room ->
        val center = PlanRooms.center(floor, room)
        val (width, height) = PlanRooms.clearance(floor, room, center)
        Label(room, center, width, height)
    }
}

/** Where the whole image appears inside the canvas. */
private class PlanFrame(width: Float, height: Float, private val bitmap: Bitmap) {
    val scale = min(width / bitmap.width, height / bitmap.height)
    private val left = (width - bitmap.width * scale) / 2
    private val top = (height - bitmap.height * scale) / 2

    fun offset(point: PlanPoint) =
        Offset(left + point.x * bitmap.width * scale, top + point.y * bitmap.height * scale)

    fun touch(position: Offset, reach: Float): PlanTouch {
        val x = (position.x - left) / (bitmap.width * scale)
        val y = (position.y - top) / (bitmap.height * scale)
        return PlanTouch(PlanPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f)), (reach / scale).toDouble())
    }

    fun path(room: PlanRoom) = Path().apply {
        fillType = PathFillType.EvenOdd
        (room.holes + listOf(room.outline)).forEach { loop ->
            loop.map(::offset).forEachIndexed { index, (x, y) -> if (index == 0) moveTo(x, y) else lineTo(x, y) }
            close()
        }
    }

    fun contains(position: Offset) = position.x in left..left + bitmap.width * scale &&
        position.y in top..top + bitmap.height * scale
}

private val Ink = Color(0xFF14251F)
private val Lime = Color(0xFFC0F565)
private val WallColor = Color(0xFF14AD9C)
private val ScaleColor = Color(0xFFFF9800)
private val DoorColor = Color(0xFFE65100)
private val WindowColor = Color(0xFF7C4DFF)
private val PerspectiveColor = Color(0xFFFFC107)
private val GuideColor = Color(0xFFD81B60)
private val LooseEndColor = Color(0xFFFF6D00)
private val SnapReach = 16.dp
private val HandleReach = 28.dp

/** Lines, handles and labels keep the same size on screen at any [zoom], so they never hide the drawing. */
@Composable
internal fun FloorPlanCanvas(
    bitmap: Bitmap,
    floor: PlanFloor,
    pending: PlanPoint?,
    perspectiveCorners: List<PlanPoint>,
    showLines: Boolean,
    showMeasurements: Boolean,
    zoom: Float,
    handles: WallHandles?,
    draftOpening: PlanOpening?,
    rooms: RoomLayer?,
    onTap: (PlanTouch) -> Unit
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val text = rememberTextMeasurer(cacheSize = 64)
    val currentFloor by rememberUpdatedState(floor)
    val currentZoom by rememberUpdatedState(zoom)
    val currentHandles by rememberUpdatedState(handles)
    val currentTap by rememberUpdatedState(onTap)
    Box(Modifier.fillMaxSize().background(Color(0xFF26333A))) {
        Image(
            bitmap = image,
            contentDescription = "Planta original importada",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(bitmap) {
                    detectTapGestures { position ->
                        val frame = PlanFrame(size.width.toFloat(), size.height.toFloat(), bitmap)
                        if (frame.contains(position)) currentTap(frame.touch(position, SnapReach.toPx() / currentZoom))
                    }
                }
                .pointerInput(bitmap) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val active = currentHandles ?: return@awaitEachGesture
                        val onDrag = active.onDrag ?: return@awaitEachGesture
                        val wall = currentFloor.walls.getOrNull(active.wall) ?: return@awaitEachGesture
                        val frame = PlanFrame(size.width.toFloat(), size.height.toFloat(), bitmap)
                        val end = WallEnd.entries.minBy { (frame.offset(wall.at(it)) - down.position).getDistance() }
                        // The end keeps its distance from the finger, so it stays visible and does not jump.
                        val grip = frame.offset(wall.at(end)) - down.position
                        if (grip.getDistance() > HandleReach.toPx() / currentZoom) return@awaitEachGesture
                        down.consume()
                        var moved = false
                        val finished = drag(down.id) { change ->
                            change.consume()
                            moved = moved || (change.position - down.position).getDistance() * currentZoom > 4.dp.toPx()
                            if (moved) onDrag(end, frame.touch(change.position + grip, SnapReach.toPx() / currentZoom))
                        }
                        if (finished && moved) currentHandles?.onDrop?.invoke() else currentHandles?.onCancel?.invoke()
                    }
                }
        ) {
            val frame = PlanFrame(size.width, size.height, bitmap)
            val unit = 1.dp.toPx() / zoom
            fun line(color: Color, a: PlanPoint, b: PlanPoint, width: Float, effect: PathEffect? = null) =
                drawLine(color, frame.offset(a), frame.offset(b), width * unit, StrokeCap.Round, effect)
            fun dot(color: Color, point: PlanPoint, radius: Float = 7f) =
                drawCircle(color, radius * unit, frame.offset(point))

            rooms?.rooms?.all?.forEach { room ->
                val selected = room == rooms.selected
                drawPath(frame.path(room), if (selected) Lime.copy(alpha = .55f) else WallColor.copy(alpha = .14f))
            }
            val refA = floor.referenceStart
            val refB = floor.referenceEnd
            if (refA != null && refB != null) line(ScaleColor, refA, refB, 3f)
            val edited = handles?.let { floor.walls.getOrNull(it.wall) }
            if (showLines) {
                floor.walls.forEach { wall ->
                    line(WallColor, wall.start, wall.end, 4f)
                    dot(WallColor, wall.start, 3.5f)
                    dot(WallColor, wall.end, 3.5f)
                }
            }
            if (edited != null) {
                line(Ink, edited.start, edited.end, 8f)
                line(Lime, edited.start, edited.end, 4f)
            }
            if (showLines) {
                floor.openings.forEach { opening -> span(floor, opening)?.let { (a, b) ->
                    line(Color.White, a, b, 8f)
                    line(openingColor(opening), a, b, 5f)
                } }
            }
            // Not added yet: a dashed outline shows where it would be.
            draftOpening?.let { opening -> span(floor, opening)?.let { (a, b) ->
                line(Color.White, a, b, 12f)
                line(openingColor(opening), a, b, 6f, PathEffect.dashPathEffect(floatArrayOf(5 * unit, 9 * unit)))
            } }
            perspectiveCorners.forEachIndexed { index, point ->
                dot(PerspectiveColor, point)
                if (index > 0) line(PerspectiveColor, perspectiveCorners[index - 1], point, 2f)
            }
            if (perspectiveCorners.size == 4) line(PerspectiveColor, perspectiveCorners[3], perspectiveCorners[0], 2f)
            floor.alignmentPoint?.let { dot(Color(0xFFE91E63), it) }
            floor.secondAlignmentPoint?.let { second ->
                dot(Color(0xFF00BCD4), second)
                floor.alignmentPoint?.let { line(Color(0xFF00BCD4), it, second, 2f) }
            }
            handles?.guides?.forEach { (from, to) ->
                line(GuideColor, from, to, 1.5f, PathEffect.dashPathEffect(floatArrayOf(6 * unit, 5 * unit)))
            }
            if (showMeasurements) floor.walls.forEachIndexed { index, wall ->
                FloorPlanMath.wallLengthMeters(floor, wall)?.let { meters ->
                    measurement(text, "${formatMeters(meters)} m", index == handles?.wall,
                        frame.offset(wall.start), frame.offset(wall.end), zoom)
                }
            }
            rooms?.rooms?.looseEnds?.forEach { end ->
                drawCircle(Color.White, 8 * unit, frame.offset(end))
                drawCircle(LooseEndColor, 8 * unit, frame.offset(end), style = Stroke(3 * unit))
            }
            rooms?.labels?.forEach { roomLabel(text, it, it.room == rooms.selected, frame, zoom) }
            if (edited != null) WallEnd.entries.forEach { end ->
                val center = frame.offset(edited.at(end))
                if (end == handles.fixed) {
                    val side = 16 * unit
                    drawRect(Color.White, center - Offset(side / 2, side / 2), Size(side, side))
                    drawRect(Ink, center - Offset(side / 2, side / 2), Size(side, side), style = Stroke(4 * unit))
                } else if (handles.onDrag != null) {
                    drawCircle(Color.White, 10 * unit, center)
                    drawCircle(Ink, 10 * unit, center, style = Stroke(3 * unit))
                }
            }
            pending?.let { dot(Color.White, it, 9f); dot(Color(0xFFF44336), it) }
        }
    }
}

private fun openingColor(opening: PlanOpening) = if (opening.type == OpeningType.DOOR) DoorColor else WindowColor

/** Both ends of an opening on the plan, or null when it does not fit its wall. */
private fun span(floor: PlanFloor, opening: PlanOpening): Pair<PlanPoint, PlanPoint>? {
    val range = FloorPlanMath.openingRange(floor, opening) ?: return null
    val wall = floor.walls[opening.wallIndex]
    val length = FloorPlanMath.wallLengthMeters(floor, wall) ?: return null
    fun at(meters: Double): PlanPoint {
        val fraction = (meters / length).toFloat().coerceIn(0f, 1f)
        return PlanPoint(wall.start.x + (wall.end.x - wall.start.x) * fraction,
            wall.start.y + (wall.end.y - wall.start.y) * fraction)
    }
    return at(range.start) to at(range.endInclusive)
}

/** Along the wall and beside it, like a dimension in a technical drawing, so labels of crossing walls stay apart. */
private fun DrawScope.measurement(
    measurer: TextMeasurer, label: String, highlighted: Boolean, start: Offset, end: Offset, zoom: Float
) {
    val layout = measurer.measure(label, TextStyle(
        color = if (highlighted) Lime else Ink, fontSize = (11 / zoom).sp, fontWeight = FontWeight.SemiBold
    ))
    val unit = 1.dp.toPx() / zoom
    val box = Size(layout.size.width + 8 * unit, layout.size.height + 2 * unit)
    val middle = (start + end) / 2f
    val corner = middle - Offset(box.width / 2, box.height + 6 * unit)
    rotate(readableAngle(end - start), middle) {
        drawRoundRect(if (highlighted) Ink else Color.White.copy(alpha = .88f), corner, box, CornerRadius(5 * unit))
        drawText(layout, topLeft = corner + Offset(4 * unit, unit))
    }
}

/** Name and area in the middle of a room. What does not fit is left out until the plan is enlarged. */
private fun DrawScope.roomLabel(
    measurer: TextMeasurer, label: RoomLayer.Label, selected: Boolean, frame: PlanFrame, zoom: Float
) {
    val style = TextStyle(color = Ink, fontSize = (12 / zoom).sp, textAlign = TextAlign.Center)
    val area = "${formatMeters(label.room.areaM2)} m²"
    val full = buildAnnotatedString {
        label.room.name?.let { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(it) }; append("\n") }
        append(area)
    }
    val options = listOf(full, AnnotatedString(area)).map { measurer.measure(it, style) }
    val layout = options.firstOrNull { it.size.width <= label.width * frame.scale && it.size.height <= label.height * frame.scale }
        ?: options.first().takeIf { selected } ?: return
    drawText(layout, topLeft = frame.offset(label.at) - Offset(layout.size.width / 2f, layout.size.height / 2f))
}

/** Direction of the wall in degrees, turned so that the text is never upside down. */
private fun readableAngle(direction: Offset): Float {
    val degrees = Math.toDegrees(atan2(direction.y, direction.x).toDouble()).toFloat()
    return when {
        degrees >= 89.5f -> degrees - 180
        degrees < -90.5f -> degrees + 180
        else -> degrees
    }
}
