package br.com.medidor.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.RoomPoint
import br.com.medidor.app.domain.RoomShape
import br.com.medidor.app.domain.ScanText
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private fun path(points: List<Offset>) = Path().apply {
    points.forEachIndexed { i, point -> if (i == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }
    close()
}

/** Floor plan seen from above, with the length of every wall. */
@Composable
internal fun RoomPlan(room: RoomShape) {
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, color = colors.onSurface)
    val lengths = room.wallLengths.joinToString { ScanText.length(it) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.15f).clip(ScanCardShape).background(colors.surfaceVariant)
        .semantics { contentDescription = "Planta do cômodo. Paredes: $lengths" }) {
        val minX = room.corners.minOf { it.x }
        val minZ = room.corners.minOf { it.z }
        val spanX = room.corners.maxOf { it.x } - minX
        val spanZ = room.corners.maxOf { it.z } - minZ
        val scale = minOf(size.width * .72 / spanX, size.height * .72 / spanZ)
        fun place(point: RoomPoint) = Offset(
            (size.width / 2 + (point.x - minX - spanX / 2) * scale).toFloat(),
            (size.height / 2 + (point.z - minZ - spanZ / 2) * scale).toFloat())
        val outline = path(room.corners.map(::place))
        drawPath(outline, colors.primaryContainer)
        drawPath(outline, colors.onSurface, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        room.walls.forEach { (a, b) ->
            val text = measurer.measure(ScanText.length(a.distanceTo(b)), style)
            val padding = 5.dp.toPx()
            val box = Size(text.size.width + padding * 2, text.size.height + padding)
            val middle = (place(a) + place(b)) / 2f
            val corner = Offset(
                (middle.x - box.width / 2).coerceIn(0f, (size.width - box.width).coerceAtLeast(0f)),
                (middle.y - box.height / 2).coerceIn(0f, (size.height - box.height).coerceAtLeast(0f)))
            drawRoundRect(colors.surface, corner, box, CornerRadius(box.height / 2))
            drawText(text, topLeft = corner + Offset(padding, padding / 2))
        }
    }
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
            room.walls.sortedBy { (a, b) -> toward(a) + toward(b) }.forEach { wall ->
                val (a, b) = wall
                val face = path(listOf(place(a, 0.0), place(b, 0.0), place(b, room.height), place(a, room.height)))
                if (room.innerFaceVisible(wall, turnSin, turnCos)) {
                    // A little shade on the walls seen from the side separates them at the corners.
                    val shade = .10f * abs((b.x - a.x) * turnSin + (b.z - a.z) * turnCos).toFloat() / a.distanceTo(b).toFloat()
                    drawPath(face, lerp(colors.surface, colors.onSurface, shade))
                    drawPath(face, colors.onSurface, style = line)
                } else drawPath(face, colors.onSurface.copy(alpha = .3f), style = line)
            }
        }
        ScanNote("Arraste para girar e use dois dedos para aproximar.")
    }
}
