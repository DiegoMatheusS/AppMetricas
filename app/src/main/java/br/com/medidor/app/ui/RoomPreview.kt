package br.com.medidor.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.RoomPoint
import br.com.medidor.app.domain.RoomShape
import br.com.medidor.app.domain.ScanText
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private fun path(points: List<Offset>) = Path().apply {
    points.forEachIndexed { i, point -> if (i == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }
    close()
}

/** Floor plan seen from above, with the length of every wall outside the room. */
@Composable
internal fun RoomPlan(room: RoomShape) {
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, color = colors.onSurface)
    val lengths = room.wallLengths.joinToString { ScanText.length(it) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.15f).clip(ScanCardShape).background(colors.surfaceVariant)
        .semantics { contentDescription = "Planta do cômodo. Paredes: $lengths" }) {
        val minX = room.corners.minOf { it.x }
        val minZ = room.corners.minOf { it.z }
        val spanX = room.corners.maxOf { it.x } - minX
        val spanZ = room.corners.maxOf { it.z } - minZ
        val padding = 5.dp.toPx()
        val away = 6.dp.toPx()
        val labels = room.wallLengths.map { measurer.measure(ScanText.length(it), style) }
        val boxes = labels.map { Size(it.size.width + padding * 2, it.size.height + padding) }
        // Room for the lengths on every side.
        val scale = minOf((size.width - 2 * (boxes.maxOf { it.width } + 1.5f * away)) / spanX,
            (size.height - 2 * (boxes.maxOf { it.height } + 1.5f * away)) / spanZ)
        fun place(point: RoomPoint) = Offset(
            (size.width / 2 + (point.x - minX - spanX / 2) * scale).toFloat(),
            (size.height / 2 + (point.z - minZ - spanZ / 2) * scale).toFloat())
        val outline = path(room.corners.map(::place))
        drawPath(outline, colors.primaryContainer)
        drawPath(outline, colors.onSurface, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        room.openings.forEach { opening ->
            val (a, b) = room.ends(opening)
            val inward = room.inward(room.walls[opening.wall]).let { Offset(it.x.toFloat(), it.z.toFloat()) }
            drawOpening(opening.type, place(a), place(b), inward, colors)
        }
        room.walls.forEachIndexed { index, wall ->
            val box = boxes[index]
            val inward = room.inward(wall)
            val reach = (abs(inward.x) * box.width / 2 + abs(inward.z) * box.height / 2).toFloat() + away
            val middle = (place(wall.first) + place(wall.second)) / 2f - Offset(inward.x.toFloat(), inward.z.toFloat()) * reach
            val corner = Offset(
                (middle.x - box.width / 2).coerceIn(0f, (size.width - box.width).coerceAtLeast(0f)),
                (middle.y - box.height / 2).coerceIn(0f, (size.height - box.height).coerceAtLeast(0f)))
            drawRoundRect(colors.surface, corner, box, CornerRadius(box.height / 2))
            drawText(labels[index], topLeft = corner + Offset(padding, padding / 2))
        }
    }
}

/** Usual symbols of a floor plan: a door with its swing and a window with two lines. */
private fun DrawScope.drawOpening(type: OpeningType, a: Offset, b: Offset, inward: Offset, colors: ColorScheme) {
    val gap = 5.dp.toPx()
    val thin = 1.5.dp.toPx()
    drawLine(colors.surface, a, b, gap)
    if (type == OpeningType.WINDOW) {
        for (side in listOf(-1, 1)) {
            val shift = inward * (side * (gap - thin) / 2)
            drawLine(colors.onSurface, a + shift, b + shift, thin)
        }
        return
    }
    val width = (b - a).getDistance()
    drawLine(colors.onSurface, a, a + inward * width, thin * 1.4f)
    val from = Math.toDegrees(atan2(b.y - a.y, b.x - a.x).toDouble()).toFloat()
    val clockwise = (b.x - a.x) * inward.y - (b.y - a.y) * inward.x > 0
    drawArc(colors.onSurface, from, if (clockwise) 90f else -90f, false,
        a - Offset(width, width), Size(width * 2, width * 2), style = Stroke(thin))
}

/** The room as an open box: walls between the viewer and the floor are only outlined. */
@Composable
internal fun RoomModel(room: RoomShape) {
    val colors = MaterialTheme.colorScheme
    var yaw by remember(room) { mutableFloatStateOf(.6f) }
    var elevation by remember(room) { mutableFloatStateOf(.75f) }
    var zoom by remember(room) { mutableFloatStateOf(1f) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.15f).clip(ScanCardShape).background(colors.surfaceVariant)
            .semantics { contentDescription = "Modelo 3D do cômodo. Arraste para girar." }
            .pointerInput(room) {
                detectTransformGestures { _, pan, scale, rotation ->
                    yaw -= pan.x * .008f + Math.toRadians(rotation.toDouble()).toFloat()
                    elevation = (elevation + pan.y * .006f).coerceIn(.15f, 1.5f)
                    zoom = (zoom * scale).coerceIn(.6f, 4f)
                }
            }) {
            val turnCos = cos(yaw.toDouble())
            val turnSin = sin(yaw.toDouble())
            val tiltCos = cos(elevation.toDouble())
            val tiltSin = sin(elevation.toDouble())
            val centerX = (room.corners.minOf { it.x } + room.corners.maxOf { it.x }) / 2
            val centerZ = (room.corners.minOf { it.z } + room.corners.maxOf { it.z }) / 2
            val reach = room.corners.maxOf { it.distanceTo(RoomPoint(centerX, centerZ)) }
            // Radius of the ball around the room: it fits from every angle.
            val scale = minOf(size.width, size.height) * .47 / hypot(reach, room.height / 2) * zoom
            fun toward(point: RoomPoint) = (point.x - centerX) * turnSin + (point.z - centerZ) * turnCos
            fun place(point: RoomPoint, height: Double): Offset {
                val right = (point.x - centerX) * turnCos - (point.z - centerZ) * turnSin
                val up = (height - room.height / 2) * tiltCos - toward(point) * tiltSin
                return Offset((size.width / 2 + right * scale).toFloat(), (size.height / 2 - up * scale).toFloat())
            }
            val line = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
            drawPath(path(room.corners.map { place(it, 0.0) }), colors.primaryContainer)
            // Farther walls first, so that the nearer ones of an L-shaped room cover them.
            room.walls.withIndex().sortedBy { (_, wall) -> toward(wall.first) + toward(wall.second) }.forEach { (index, wall) ->
                val (a, b) = wall
                val visible = room.innerFaceVisible(wall, turnSin, turnCos)
                val face = path(listOf(place(a, 0.0), place(b, 0.0), place(b, room.height), place(a, room.height)))
                if (visible) {
                    // A little shade on the walls seen from the side separates them at the corners.
                    val shade = .10f * abs((b.x - a.x) * turnSin + (b.z - a.z) * turnCos).toFloat() / a.distanceTo(b).toFloat()
                    drawPath(face, lerp(colors.surface, colors.onSurface, shade))
                    drawPath(face, colors.onSurface, style = line)
                } else drawPath(face, colors.onSurface.copy(alpha = .3f), style = line)
                room.openings.filter { it.wall == index }.forEach { opening ->
                    val (from, to) = room.ends(opening)
                    val hole = path(listOf(place(from, opening.sill), place(to, opening.sill), place(to, opening.top), place(from, opening.top)))
                    if (visible) drawPath(hole, if (opening.type == OpeningType.DOOR) colors.secondaryContainer else colors.surfaceVariant)
                    drawPath(hole, colors.onSurface.copy(alpha = if (visible) 1f else .3f), style = line)
                }
            }
        }
        ScanNote("Arraste para girar e use dois dedos para aproximar.")
    }
}
