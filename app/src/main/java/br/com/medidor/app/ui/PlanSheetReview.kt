package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.SheetFormat
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A photo waiting for the person to confirm it. With [cropping] only the sheet between the [corners] is used;
 * a picture that is not a photo of a sheet is used as it is.
 */
internal data class PlanSheetDraft(val photo: Bitmap, val corners: List<PlanPoint>, val cropping: Boolean)

private data class PhotoFrame(val left: Float, val top: Float, val width: Float, val height: Float)

/** The margin keeps the handles whole and away from the edge where Android's back gesture starts. */
private val PhotoMargin = 28.dp

private fun photoFrame(width: Float, height: Float, margin: Float, photo: Bitmap): PhotoFrame {
    val scale = min((width - 2 * margin).coerceAtLeast(1f) / photo.width,
        (height - 2 * margin).coerceAtLeast(1f) / photo.height)
    val w = photo.width * scale
    val h = photo.height * scale
    return PhotoFrame((width - w) / 2, (height - h) / 2, w, h)
}

/**
 * Drags move the nearest corner by the finger's displacement, so the finger never hides it.
 * [onMove] receives the corner index and the displacement as fractions of the photo.
 */
@Composable
internal fun PlanSheetCorners(draft: PlanSheetDraft, onMove: (Int, Float, Float) -> Unit) {
    val image = remember(draft.photo) { draft.photo.asImageBitmap() }
    val corners by rememberUpdatedState(draft.corners)
    val move by rememberUpdatedState(onMove)
    var active by remember(draft.photo) { mutableIntStateOf(-1) }
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = if (draft.cropping) "Cantos da folha" else "Foto da planta" }
        .pointerInput(draft.photo, draft.cropping) {
            if (draft.cropping) detectDragGestures(
                onDragStart = { touch ->
                    val frame = photoFrame(size.width.toFloat(), size.height.toFloat(),
                        PhotoMargin.toPx(), draft.photo)
                    active = corners.indices.minBy {
                        (Offset(frame.left + corners[it].x * frame.width,
                            frame.top + corners[it].y * frame.height) - touch).getDistanceSquared()
                    }
                },
                onDragEnd = { active = -1 },
                onDragCancel = { active = -1 }
            ) { change, drag ->
                change.consume()
                if (active in corners.indices) {
                    val frame = photoFrame(size.width.toFloat(), size.height.toFloat(),
                        PhotoMargin.toPx(), draft.photo)
                    move(active, drag.x / frame.width, drag.y / frame.height)
                }
            }
        }) {
        val frame = photoFrame(size.width, size.height, PhotoMargin.toPx(), draft.photo)
        drawImage(image, dstOffset = IntOffset(frame.left.roundToInt(), frame.top.roundToInt()),
            dstSize = IntSize(frame.width.roundToInt().coerceAtLeast(1), frame.height.roundToInt().coerceAtLeast(1)))
        if (!draft.cropping) return@Canvas
        val points = draft.corners.map { Offset(frame.left + it.x * frame.width, frame.top + it.y * frame.height) }
        val outline = Path().apply {
            points.forEachIndexed { index, point ->
                if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
            }
            close()
        }
        val lime = Color(0xFFC0F565)
        drawPath(outline, lime.copy(alpha = .12f))
        drawPath(outline, Color(0xFF14251F), style = Stroke(5.dp.toPx()))
        drawPath(outline, lime, style = Stroke(2.5.dp.toPx()))
        points.forEachIndexed { index, point ->
            val radius = (if (index == active) 15.dp else 11.dp).toPx()
            drawCircle(Color(0xFF14251F), radius, point, style = Stroke(5.dp.toPx()))
            drawCircle(lime, radius, point, style = Stroke(2.5.dp.toPx()))
            drawCircle(lime, 2.dp.toPx(), point)
        }
    }
}

/** Dock content while the person checks the photo. The sheet only matters while it is being cropped. */
@Composable
internal fun PlanSheetActions(
    cropping: Boolean, onCropping: (Boolean) -> Unit,
    format: SheetFormat, onFormat: (SheetFormat) -> Unit,
    printedScale: Int?, onScale: (Int?) -> Unit,
    busy: Boolean, colors: ButtonColors,
    onAnalyze: () -> Unit, onRetake: () -> Unit
) {
    if (cropping) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        OptionRow("Folha", SheetFormat.entries.map { it to it.label }, format, onFormat)
        OptionRow("Escala impressa", listOf<Pair<Int?, String>>(null to "Não sei") +
            listOf(50, 75, 100, 125, 200).map { it to "1:$it" }, printedScale, onScale)
    }
    Button(enabled = !busy, onClick = onAnalyze, colors = colors, shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(50.dp)) {
        Text(if (busy) "Abrindo a planta…" else "Analisar planta", fontWeight = FontWeight.SemiBold)
    }
    MeasurementToolRow(listOf(
        MeasureAction("Outra foto", "Escolher outra foto", MeasureIcon.RESET, enabled = !busy, action = onRetake),
        if (cropping) MeasureAction("Foto inteira", "Usar a foto inteira sem recortar", MeasureIcon.GALLERY,
            enabled = !busy) { onCropping(false) }
        else MeasureAction("Recortar", "Recortar a folha", MeasureIcon.EDGES, enabled = !busy) { onCropping(true) }
    ), columns = 2)
}

@Composable
private fun <T> OptionRow(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 12.sp)
        options.forEach { (value, label) ->
            FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(labelColor = Color.White,
                    selectedContainerColor = Color(0xFFC0F565), selectedLabelColor = Color(0xFF14251F)))
        }
    }
}
