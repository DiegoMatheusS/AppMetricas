package br.com.medidor.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.SnappedPoint
import br.com.medidor.app.domain.WallEdit
import br.com.medidor.app.domain.WallEditing
import br.com.medidor.app.domain.WallEnd
import br.com.medidor.app.domain.WallSession
import br.com.medidor.app.domain.WallStep

/** Decimal typed with comma or point; null while it is not a positive number. */
internal fun positiveNumber(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

/** A corner still under the finger; nothing is saved until it is released. */
internal data class CornerDrag(val end: WallEnd, val snap: SnappedPoint, val preview: PlanFloor)

/** Selected wall on the plan. Its ends can be dragged when [draggable]. */
internal fun wallHandles(
    floor: PlanFloor, session: WallSession, drag: CornerDrag?, draggable: Boolean,
    onDrag: (CornerDrag?) -> Unit, onDrop: () -> Unit
): WallHandles? {
    val index = session.selected?.takeIf { it in floor.walls.indices } ?: return null
    return WallHandles(
        wall = index,
        fixed = session.fixed,
        guides = drag?.let { d -> d.snap.guides.map { it to d.snap.point } }.orEmpty(),
        onDrag = if (!draggable) null else { end, touch ->
            val snap = WallEditing.snapCorner(floor, index, end, touch.point, touch.tolerance)
            val edit = WallEditing.moveCorner(floor, index, end, snap.point)
            // While the position is not possible, the last good one stays on screen.
            if (edit is WallEdit.Done) onDrag(CornerDrag(end, snap, edit.floor))
        },
        onDrop = onDrop,
        onCancel = { onDrag(null) }
    )
}

/**
 * Exact length, undo and removal. Always the same height, whatever is selected: the plan above
 * would otherwise move under the finger between one tap and the next.
 */
@Composable
internal fun WallPanel(floor: PlanFloor, session: WallSession, onStep: (WallStep) -> Unit, onClear: () -> Unit) {
    val index = session.selected?.takeIf { it in floor.walls.indices }
    val meters = index?.let { FloorPlanMath.wallLengthMeters(floor, floor.walls[it]) }
    var text by remember(index, meters) { mutableStateOf(meters?.let(::formatMeters).orEmpty()) }
    val typed = positiveNumber(text)
    // Called through lambdas: a reference to a local function compares equal even when what it captured changed,
    // so Compose would keep the button acting on the wall selected before.
    fun apply() { if (index != null && typed != null) onStep(session.resize(floor, typed)) }
    fun change(next: WallSession) = onStep(WallStep(next, floor))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                enabled = index != null,
                label = { Text(if (index == null) "Medida (m)" else "Parede ${index + 1} (m)", maxLines = 1) },
                isError = index != null && typed == null,
                singleLine = true,
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { apply() })
            )
            Button(enabled = index != null && typed != null, onClick = { apply() }) { Text("Aplicar") }
        }
        MeasurementToolRow(listOf(
            MeasureAction("Terminar", "Terminar de desenhar", MeasureIcon.DONE,
                enabled = session.chainFrom != null) { change(session.stopDrawing()) },
            MeasureAction("Desfazer", icon = MeasureIcon.UNDO, enabled = session.history.canUndo) {
                onStep(session.undo(floor))
            },
            MeasureAction("Refazer", icon = MeasureIcon.REDO, enabled = session.history.canRedo) {
                onStep(session.redo(floor))
            },
            MeasureAction("Lado fixo", "Trocar a ponta que fica parada", MeasureIcon.SWAP,
                enabled = index != null) { change(session.swapFixedEnd()) },
            MeasureAction("Excluir", "Excluir parede", MeasureIcon.DELETE, enabled = index != null) {
                onStep(session.deleteSelected(floor))
            },
            MeasureAction("Limpar", "Limpar paredes", MeasureIcon.RESET, enabled = floor.walls.isNotEmpty(),
                action = onClear)
        ), columns = 6)
    }
}
