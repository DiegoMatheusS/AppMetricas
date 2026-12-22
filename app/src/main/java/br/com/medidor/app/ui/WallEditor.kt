package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanViewport
import br.com.medidor.app.domain.SnappedPoint
import br.com.medidor.app.domain.WallEdit
import br.com.medidor.app.domain.WallEditing
import br.com.medidor.app.domain.WallEnd
import br.com.medidor.app.domain.WallSession
import br.com.medidor.app.domain.WallStep

/** A corner still under the finger; nothing is saved until it is released. */
private data class CornerDrag(val end: WallEnd, val snap: SnappedPoint, val preview: PlanFloor)

/** Plan where walls are drawn, or selected and adjusted when [adjusting]. */
@Composable
internal fun WallEditor(
    bitmap: Bitmap,
    floor: PlanFloor,
    session: WallSession,
    adjusting: Boolean,
    showLines: Boolean,
    showMeasurements: Boolean,
    viewport: MutableState<PlanViewport>,
    onStep: (WallStep) -> Unit
) {
    var dragging by remember(floor, session.selected) { mutableStateOf<CornerDrag?>(null) }
    val drag = dragging
    val selected = session.selected?.takeIf { it in floor.walls.indices }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ZoomablePlanCanvas(
            bitmap = bitmap,
            floor = drag?.preview ?: floor,
            pending = session.chainFrom,
            perspectiveCorners = emptyList(),
            showLines = showLines,
            showMeasurements = showMeasurements,
            viewport = viewport,
            handles = selected?.let { index ->
                WallHandles(
                    wall = index,
                    fixed = session.fixed,
                    guides = drag?.let { d -> d.snap.guides.map { it to d.snap.point } }.orEmpty(),
                    onDrag = if (!adjusting) null else { end, touch ->
                        val snap = WallEditing.snapCorner(floor, index, end, touch.point, touch.tolerance)
                        val edit = WallEditing.moveCorner(floor, index, end, snap.point)
                        // While the position is not possible, the last good one stays on screen.
                        if (edit is WallEdit.Done) dragging = CornerDrag(end, snap, edit.floor)
                    },
                    onDrop = {
                        dragging?.let { onStep(session.moveCorner(floor, it.end, it.snap.point)) }
                        dragging = null
                    },
                    onCancel = { dragging = null }
                )
            },
            onTap = { touch ->
                onStep(
                    if (adjusting) WallStep(session.select(floor, touch.point, touch.tolerance), floor)
                    else session.draw(floor, touch.point, touch.tolerance)
                )
            }
        )
        // Below the plan: a longer or shorter hint must not move the plan under the finger.
        Text(
            wallHint(drag, session, adjusting, selected != null),
            color = if (drag == null && session.notice != null) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun wallHint(drag: CornerDrag?, session: WallSession, adjusting: Boolean, selected: Boolean): String = when {
    drag != null -> drag.snap.kind.label.ifEmpty { "Posição livre" } + ". Solte para confirmar."
    session.notice != null -> session.notice
    adjusting && !selected -> "Toque na parede que você quer ajustar."
    adjusting -> "Arraste uma ponta ou digite a medida exata."
    session.chainFrom != null -> "Toque no fim da parede. A próxima continua daí."
    else -> "Toque onde a parede começa. Perto de um canto ou parede, o ponto encaixa sozinho."
}

/** Exact length and removal of the selected wall. */
@Composable
internal fun SelectedWallControls(floor: PlanFloor, session: WallSession, onStep: (WallStep) -> Unit) {
    val index = session.selected?.takeIf { it in floor.walls.indices } ?: return
    val meters = FloorPlanMath.wallLengthMeters(floor, floor.walls[index]) ?: return
    var text by remember(index, meters) { mutableStateOf(formatMeters(meters)) }
    val typed = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    fun apply() { if (typed != null) onStep(session.resize(floor, typed)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Parede ${index + 1}", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Medida exata (m)") },
                isError = typed == null,
                singleLine = true,
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { apply() })
            )
            Button(enabled = typed != null, onClick = ::apply) { Text("Aplicar medida") }
        }
        Text("A ponta com o quadrado fica parada. As paredes ligadas à outra ponta acompanham.",
            style = MaterialTheme.typography.bodySmall)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(onClick = { onStep(WallStep(session.swapFixedEnd(), floor)) }) { Text("Trocar ponta fixa") }
            SecondaryButton(onClick = { onStep(session.deleteSelected(floor)) }) { Text("Excluir parede") }
        }
    }
}

@Composable
internal fun WallHistoryControls(floor: PlanFloor, session: WallSession, onStep: (WallStep) -> Unit, onClear: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (session.chainFrom != null) Button(onClick = { onStep(WallStep(session.stopDrawing(), floor)) }) {
            Text("Terminar")
        }
        SecondaryButton(enabled = session.history.canUndo, onClick = { onStep(session.undo(floor)) }) { Text("Desfazer") }
        SecondaryButton(enabled = session.history.canRedo, onClick = { onStep(session.redo(floor)) }) { Text("Refazer") }
        SecondaryButton(enabled = floor.walls.isNotEmpty(), onClick = onClear) { Text("Limpar paredes") }
    }
}
