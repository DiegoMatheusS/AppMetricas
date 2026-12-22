package br.com.medidor.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.ModelScale

/** What the person needs to know about the model in the camera. [canPlace]: it is over a surface where it can stay. */
internal data class ModelArFrame(val message: String, val placed: Boolean = false, val canPlace: Boolean = false)

/** What the screen of the model in AR shows. */
@Stable
internal class ModelArState(onPaper: Boolean, paperWidthCm: Double) {
    var onPaper by mutableStateOf(onPaper)
    /** The 50 of 1:50, for a model that stands on a surface. */
    var denominator by mutableIntStateOf(50)
    var paperWidthCm by mutableStateOf(paperWidthCm)
    var frame by mutableStateOf(ModelArFrame("Abrindo a câmera…"))
    /** Why the camera or the sheet cannot be used. It stays until something changes. */
    var problem by mutableStateOf<String?>(null)
}

internal class ModelArActions(
    val onBack: () -> Unit, val onMode: (onPaper: Boolean) -> Unit, val onPaperWidth: (Double) -> Unit,
    val onPlace: () -> Unit, val onPickUp: () -> Unit, val onTurn: (degrees: Float) -> Unit, val onScale: (Int) -> Unit
)

/** Camera on top with nothing over it but the model, and the buttons below. */
@Composable
internal fun ModelArScreen(state: ModelArState, hasSheet: Boolean, actions: ModelArActions, camera: @Composable () -> Unit) {
    val placed = state.frame.placed
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF14251F)).safeDrawingPadding()) {
        val dockLimit = maxHeight * .6f
        DockTheme {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()
                    .semantics { contentDescription = "Câmera com a maquete" }
                    .pointerInput(state.onPaper, placed) {
                        if (!state.onPaper && !placed) detectTapGestures { if (state.frame.canPlace) actions.onPlace() }
                    }
                    .pointerInput(state.onPaper, placed) {
                        if (state.onPaper || !placed) return@pointerInput
                        var pinch = 1f
                        detectTransformGestures { _, pan, zoom, twist ->
                            actions.onTurn(pan.x / size.width * DEGREES_ACROSS - twist)
                            pinch *= zoom
                            val next = when {
                                pinch > PINCH_STEP -> ModelScale.larger(state.denominator)
                                pinch < 1 / PINCH_STEP -> ModelScale.smaller(state.denominator)
                                else -> return@detectTransformGestures
                            }
                            pinch = 1f
                            next?.let(actions.onScale)
                        }
                    }) { camera() }
                MeasurementDock(
                    title = if (state.onPaper) "Maquete no papel" else "Maquete 1:${state.denominator}",
                    message = state.problem ?: state.frame.message,
                    modifier = Modifier.heightIn(max = dockLimit).verticalScroll(rememberScrollState()),
                    collapsedAction = if (state.onPaper) null else ({ PlaceButton(state, actions, "Mover", Modifier.height(40.dp)) })
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !state.onPaper, onClick = { actions.onMode(false) }, label = { Text("Mesa ou chão") })
                        FilterChip(selected = state.onPaper, enabled = hasSheet, onClick = { actions.onMode(true) },
                            label = { Text("Folha impressa") })
                    }
                    if (state.onPaper) MetersField("Largura da folha (cm)", centimeters(state.paperWidthCm), "Aplicar",
                        enabled = { it <= WIDEST_SHEET_CM }, onApply = actions.onPaperWidth)
                    else PlaceButton(state, actions, "Mudar de lugar", Modifier.fillMaxWidth().height(50.dp))
                    val back = MeasureAction("Voltar", icon = MeasureIcon.BACK, action = actions.onBack)
                    // On the sheet, the drawing already says the place and the size of the model.
                    MeasurementToolRow(if (state.onPaper) listOf(back) else listOf(
                        back,
                        MeasureAction("Girar", "Girar a maquete", MeasureIcon.TURN, enabled = placed) { actions.onTurn(45f) },
                        MeasureAction("Menor", "Diminuir a maquete", MeasureIcon.MINUS,
                            enabled = ModelScale.smaller(state.denominator) != null) {
                            ModelScale.smaller(state.denominator)?.let(actions.onScale)
                        },
                        MeasureAction("Maior", "Aumentar a maquete", MeasureIcon.PLUS,
                            enabled = ModelScale.larger(state.denominator) != null) {
                            ModelScale.larger(state.denominator)?.let(actions.onScale)
                        }
                    ), columns = 4)
                }
            }
        }
    }
}

@Composable
private fun PlaceButton(state: ModelArState, actions: ModelArActions, moveLabel: String, modifier: Modifier) {
    if (state.frame.placed) SecondaryButton(onClick = actions.onPickUp, modifier = modifier) { Text(moveLabel) }
    else Button(onClick = actions.onPlace, enabled = state.frame.canPlace, modifier = modifier) { Text("Colocar") }
}

private fun centimeters(value: Double) = value.toString().removeSuffix(".0").replace('.', ',')

/** Turn of the model when the finger crosses the screen. */
private const val DEGREES_ACROSS = 240f
private const val PINCH_STEP = 1.25f
private const val WIDEST_SHEET_CM = 200.0
