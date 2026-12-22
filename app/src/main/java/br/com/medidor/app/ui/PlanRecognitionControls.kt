package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanRecognition
import br.com.medidor.app.domain.PlanRecognitionDraft
import br.com.medidor.app.vision.PlanImageRecognition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Suggested walls and openings, reviewed over the plan before they change the saved project. */
@Stable
internal class PlanRecognitionState(private val scope: CoroutineScope) {
    private var draft by mutableStateOf<PlanRecognitionDraft?>(null)
    /** The suggestions only make sense over the floor they came from. */
    private var source: PlanFloor? = null
    var selected by mutableStateOf<Set<Int>>(emptySet()); private set
    var doors by mutableStateOf(true)
    var windows by mutableStateOf(true)
    var busy by mutableStateOf(false); private set
    private var message by mutableStateOf<String?>(null)

    fun suggestions(floor: PlanFloor): PlanRecognitionDraft? =
        draft?.takeIf { source == floor && it.walls.isNotEmpty() }

    fun message(floor: PlanFloor): String? = when {
        busy -> "Analisando a planta…"
        draft != null && source != floor -> "A planta mudou depois da análise. Reconheça de novo."
        else -> message
    }

    /** The floor as it would be with the current selection. */
    fun preview(floor: PlanFloor): PlanFloor = suggestions(floor)
        ?.let { PlanRecognition.apply(floor, it, selected, doors, windows) } ?: floor

    fun analyze(bitmap: Bitmap, floor: PlanFloor) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) { PlanImageRecognition.detect(bitmap, floor) }
                source = floor
                draft = result
                selected = result.walls.indices.toSet()
                message = if (result.walls.isEmpty()) "Não encontrei paredes. Confira a escala e o contraste da planta."
                    else "Toque numa parede para incluir ou retirar. Confira cada porta e janela."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.localizedMessage ?: "Falha ao analisar a planta." }
            finally { busy = false }
        }
    }

    fun toggle(floor: PlanFloor, point: PlanPoint) {
        val index = suggestions(floor)?.let { PlanRecognition.nearest(it, point) } ?: return
        selected = if (index in selected) selected - index else selected + index
    }

    fun toggleAll(floor: PlanFloor) {
        selected = if (selected.isEmpty()) suggestions(floor)?.walls?.indices?.toSet().orEmpty() else emptySet()
    }

    fun discard(reason: String? = null) {
        draft = null
        message = reason
    }
}

@Composable
internal fun rememberPlanRecognition(): PlanRecognitionState {
    val scope = rememberCoroutineScope()
    return remember(scope) { PlanRecognitionState(scope) }
}

@Composable
internal fun PlanRecognitionPanel(
    state: PlanRecognitionState, bitmap: Bitmap, floor: PlanFloor, onApply: (PlanFloor) -> Unit
) {
    val suggestions = state.suggestions(floor)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (suggestions == null) {
            Button(enabled = floor.calibrated && !state.busy, onClick = { state.analyze(bitmap, floor) }) {
                Text(if (state.busy) "Analisando planta…" else "Reconhecer paredes, portas e janelas")
            }
            if (!floor.calibrated) Text("Marque a escala antes, para reconhecer as dimensões.",
                style = MaterialTheme.typography.bodySmall)
        } else {
            Text("${state.selected.size} de ${suggestions.walls.size} paredes • " +
                "${suggestions.openings.count { it.type == OpeningType.DOOR }} portas • " +
                "${suggestions.openings.count { it.type == OpeningType.WINDOW }} janelas sugeridas",
                style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = state.doors, onClick = { state.doors = !state.doors }, label = { Text("Portas") })
                FilterChip(selected = state.windows, onClick = { state.windows = !state.windows },
                    label = { Text("Janelas") })
                SecondaryButton(onClick = { state.toggleAll(floor) }) {
                    Text(if (state.selected.isEmpty()) "Selecionar todas" else "Limpar seleção")
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = state.selected.isNotEmpty(), onClick = {
                    onApply(state.preview(floor))
                    state.discard("Sugestões aplicadas. Ajuste paredes e aberturas no editor.")
                }) { Text("Aplicar seleção") }
                SecondaryButton(onClick = { state.discard() }) { Text("Descartar") }
            }
        }
    }
}

/** Recognition with its own view of the plan, for pages that scroll. */
@Composable
internal fun PlanRecognitionControls(bitmap: Bitmap, floor: PlanFloor, onApply: (PlanFloor) -> Unit) {
    val state = rememberPlanRecognition()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.message(floor)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (state.suggestions(floor) != null) ZoomablePlanCanvas(bitmap, state.preview(floor), showMeasurements = false) {
            state.toggle(floor, it.point)
        }
        PlanRecognitionPanel(state, bitmap, floor, onApply)
    }
}
