package br.com.medidor.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.PlanRoom
import br.com.medidor.app.domain.PlanRooms

private val CommonNames = listOf("Sala", "Quarto", "Cozinha", "Banheiro", "Suíte", "Varanda", "Corredor",
    "Lavanderia", "Garagem", "Escritório")

/** Rooms closed by the walls. Common names take one tap; any other can be typed. */
@Composable
internal fun RoomPanel(editor: PlanEditorState) {
    val rooms = editor.rooms.all
    if (rooms.isEmpty()) return
    val room = editor.selectedRoom
    var text by remember(room?.outline, room?.name) { mutableStateOf(room?.name.orEmpty()) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Rooms too small to be touched on the plan can be chosen here.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rooms.forEach { item ->
                FilterChip(selected = item == room, onClick = { editor.selectRoom(item) },
                    label = { Text("${item.name ?: "Sem nome"} · ${formatMeters(item.areaM2)} m²") })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(PlanRooms.NAME_LIMIT) },
                enabled = room != null,
                label = { Text("Nome do cômodo", maxLines = 1) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { editor.renameRoom(text) })
            )
            Button(enabled = room != null && text.trim() != room.name.orEmpty(), onClick = { editor.renameRoom(text) }) {
                Text("Aplicar")
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommonNames.forEach { name ->
                SuggestionChip(enabled = room != null, onClick = { editor.renameRoom(name) }, label = { Text(name) })
            }
        }
    }
}

internal fun roomHint(rooms: PlanRooms, selected: PlanRoom?): String = when {
    selected != null -> "${formatMeters(selected.areaM2)} m² entre as linhas das paredes, com perímetro de " +
        "${formatMeters(selected.perimeterMeters)} m. Escolha um nome."
    rooms.all.isNotEmpty() -> "Toque num cômodo para dar um nome. Total: ${formatMeters(rooms.totalM2)} m²." +
        if (rooms.looseEnds.isEmpty()) "" else " As pontas em laranja não encostam em outra parede."
    rooms.looseEnds.isNotEmpty() -> "Nenhum cômodo fechado. Em Ajustar, leve as pontas marcadas em laranja até outra parede."
    else -> "Nenhum cômodo fechado. As paredes precisam dar a volta completa."
}
