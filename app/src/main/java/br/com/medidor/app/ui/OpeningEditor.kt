package br.com.medidor.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanOpening

/** Door or window being placed; the texts stay as typed until they form a valid opening. */
@Stable
internal class OpeningDraft {
    var type by mutableStateOf(OpeningType.DOOR); private set
    var width by mutableStateOf("0,90")
    var height by mutableStateOf("2,10")
    var sill by mutableStateOf("0,00")
    /** From the marked corner of the wall to the nearest side of the opening. */
    var distance by mutableStateOf("0,00")

    fun choose(choice: OpeningType) {
        type = choice
        width = if (choice == OpeningType.DOOR) "0,90" else "1,20"
        height = if (choice == OpeningType.DOOR) "2,10" else "1,20"
        sill = if (choice == OpeningType.DOOR) "0,00" else "0,90"
    }

    /** Centers the opening on a touch, without passing the ends of the wall. */
    fun place(fraction: Double, wallMeters: Double) {
        val size = number(width) ?: 0.0
        distance = formatMeters((fraction * wallMeters - size / 2).coerceIn(0.0, (wallMeters - size).coerceAtLeast(0.0)))
    }

    fun opening(floor: PlanFloor, wall: Int): PlanOpening? {
        val length = floor.walls.getOrNull(wall)?.let { FloorPlanMath.wallLengthMeters(floor, it) } ?: return null
        val size = number(width) ?: return null
        // Two decimals can place the side a few millimeters past the end of the wall.
        val start = (number(distance) ?: return null).let { if (it + size - length in 0.0..0.01) length - size else it }
        return PlanOpening(wall, type, (start + size / 2) / length, size,
            if (type == OpeningType.DOOR) 0.0 else number(sill) ?: return null, number(height) ?: return null)
    }

    private fun number(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** Doors and windows of the selected wall. Placement is always confirmed by the user, never detected here. */
@Composable
internal fun OpeningPanel(
    floor: PlanFloor, selectedWall: Int?, draft: OpeningDraft,
    canUndo: Boolean, onUndo: () -> Unit, onUpdate: (PlanFloor) -> Unit
) {
    val candidate = selectedWall?.let { draft.opening(floor, it) }?.takeIf { FloorPlanMath.canAddOpening(floor, it) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpeningType.entries.forEach { choice ->
                FilterChip(selected = draft.type == choice, onClick = { draft.choose(choice) },
                    label = { Text(choice.label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Meters("Do canto", draft.distance, Modifier.weight(1f)) { draft.distance = it }
            Meters("Largura", draft.width, Modifier.weight(1f)) { draft.width = it }
            Meters("Altura", draft.height, Modifier.weight(1f)) { draft.height = it }
            if (draft.type == OpeningType.WINDOW)
                Meters("Peitoril", draft.sill, Modifier.weight(1f)) { draft.sill = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = candidate != null, modifier = Modifier.weight(1f), onClick = {
                candidate?.let { onUpdate(floor.copy(openings = floor.openings + it)) }
            }) { Text("Adicionar ${draft.type.label.lowercase()}") }
            SecondaryButton(enabled = canUndo, onClick = onUndo) { Text("Desfazer") }
        }
        // One line, however many there are, so that the plan above stays still.
        Row(Modifier.heightIn(min = 48.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val present = floor.openings.withIndex().filter { selectedWall == null || it.value.wallIndex == selectedWall }
            if (present.isEmpty()) Text(if (selectedWall == null) "Nenhuma porta ou janela neste andar."
                else "Nenhuma porta ou janela na parede ${selectedWall + 1}.", style = MaterialTheme.typography.bodySmall)
            present.forEach { (index, opening) ->
                AssistChip(onClick = {
                    onUpdate(floor.copy(openings = floor.openings.filterIndexed { i, _ -> i != index }))
                }, label = {
                    Text("Remover ${opening.type.label.lowercase()} de ${formatMeters(opening.widthMeters)} m" +
                        if (selectedWall == null) " (parede ${opening.wallIndex + 1})" else "")
                })
            }
        }
    }
}

@Composable
internal fun Meters(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label, maxLines = 1) },
        modifier = modifier, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}
