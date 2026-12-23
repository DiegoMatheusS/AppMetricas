package br.com.medidor.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.ModelPlacement
import br.com.medidor.app.domain.ModelScale
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What the person needs to know about the model in the camera. Without [canPlace] the camera does not know where it is. */
internal data class ModelArFrame(val message: String, val placed: Boolean = false, val canPlace: Boolean = false)

/** What the buttons with - and + change. */
internal enum class ModelAdjustment(val label: String, val description: String, val icon: MeasureIcon) {
    SIZE("Tamanho", "Mudar o tamanho da maquete", MeasureIcon.SCALE),
    HEIGHT("Altura", "Subir ou descer a maquete", MeasureIcon.RULER),
    TURN("Girar", "Girar a maquete", MeasureIcon.TURN),
    PLACE("Mover", "Mover a maquete", MeasureIcon.MOVE)
}

/** What the screen of the model in AR shows. */
@Stable
internal class ModelArState(onPaper: Boolean, paperWidthCm: Double) {
    var onPaper by mutableStateOf(onPaper)
    var placement by mutableStateOf(ModelPlacement())
    var adjustment by mutableStateOf(ModelAdjustment.SIZE)
    /** Real sides of the building on the ground, in meters. */
    var ground by mutableStateOf<Pair<Double, Double>?>(null)
    var paperWidthCm by mutableStateOf(paperWidthCm)
    var frame by mutableStateOf(ModelArFrame("Abrindo a câmera…"))
    /** Why the camera or the sheet cannot be used. It stays until something changes. */
    var problem by mutableStateOf<String?>(null)
}

internal enum class ModelArMode { MINIATURE, REAL_SIZE, ON_PAPER }

internal class ModelArActions(
    val onBack: () -> Unit, val onMode: (ModelArMode) -> Unit, val onPaperWidth: (Double) -> Unit,
    val onPlace: () -> Unit, val onPickUp: () -> Unit, val onAdjust: (ModelPlacement) -> Unit,
    /** The finger went from one point of the camera to another. */
    val onDrag: (Offset, Offset) -> Unit,
    /** Meters to the right and toward the person. */
    val onNudge: (right: Double, near: Double) -> Unit
)

/** Camera on top with nothing over it but the model, and the buttons below. */
@Composable
internal fun ModelArScreen(state: ModelArState, hasSheet: Boolean, actions: ModelArActions, camera: @Composable () -> Unit) {
    val placed = state.frame.placed
    val realSize = state.placement.isRealSize
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF14251F)).safeDrawingPadding()) {
        val dockLimit = maxHeight * .6f
        DockTheme {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()
                    .semantics { contentDescription = "Câmera com a maquete" }
                    .pointerInput(state.onPaper, placed) {
                        if (state.onPaper) return@pointerInput
                        if (placed) moveTurnAndResize(state, actions)
                        else detectTapGestures { if (state.frame.canPlace) actions.onPlace() }
                    }) { camera() }
                MeasurementDock(
                    title = if (state.onPaper) "Maquete no papel" else if (realSize) "Tamanho real" else "Maquete ${scaleText(state.placement)}",
                    message = state.problem ?: state.frame.message,
                    modifier = Modifier.heightIn(max = dockLimit).verticalScroll(rememberScrollState()),
                    collapsedAction = if (state.onPaper) null else ({
                        if (placed) MeasurementQuickActions(state.adjustment.steps(state, actions))
                        else PlaceButton(state, actions, Modifier.height(40.dp))
                    })
                ) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !state.onPaper && !realSize, onClick = { actions.onMode(ModelArMode.MINIATURE) },
                            label = { Text("Miniatura") })
                        FilterChip(selected = !state.onPaper && realSize, onClick = { actions.onMode(ModelArMode.REAL_SIZE) },
                            label = { Text("Tamanho real") })
                        FilterChip(selected = state.onPaper, enabled = hasSheet, onClick = { actions.onMode(ModelArMode.ON_PAPER) },
                            label = { Text("Folha impressa") })
                    }
                    if (state.onPaper) MetersField("Largura da folha (cm)", centimeters(state.paperWidthCm), "Aplicar",
                        enabled = { it <= WIDEST_SHEET_CM }, onApply = actions.onPaperWidth)
                    else if (placed) AdjustmentRow(state, actions)
                    else PlaceButton(state, actions, Modifier.fillMaxWidth().height(50.dp))
                    val back = MeasureAction("Voltar", icon = MeasureIcon.BACK, action = actions.onBack)
                    // On the sheet, the drawing already says the place and the size of the model.
                    MeasurementToolRow(if (state.onPaper) listOf(back) else listOf(back) + ModelAdjustment.entries.map { item ->
                        MeasureAction(item.label, item.description, item.icon, enabled = placed,
                            selected = placed && item == state.adjustment) { state.adjustment = item }
                    } + MeasureAction("Tirar", "Tirar e colocar em outro lugar", MeasureIcon.RESET, enabled = placed, action = actions.onPickUp),
                        columns = 6)
                }
            }
        }
    }
}

/** One finger takes the model along its surface; two of them turn it and change its size. */
private suspend fun PointerInputScope.moveTurnAndResize(state: ModelArState, actions: ModelArActions) = awaitEachGesture {
    val first = awaitFirstDown()
    var dragging = false
    var several = false
    do {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        if (pressed.size >= 2) {
            several = true
            val zoom = event.calculateZoom()
            val twist = event.calculateRotation()
            if (zoom != 1f || twist != 0f) actions.onAdjust(state.placement.resized(zoom.toDouble()).turned(-twist.toDouble()))
        } else if (pressed.size == 1 && !several) {
            // The finger that stays after a pinch would throw the model away.
            val finger = pressed.single()
            dragging = dragging || (finger.position - first.position).getDistance() > viewConfiguration.touchSlop
            if (dragging && finger.positionChanged()) actions.onDrag(finger.previousPosition, finger.position)
        }
        event.changes.forEach { it.consume() }
    } while (pressed.isNotEmpty())
}

/** What - and + do, with the value between them; the place needs four directions. */
@Composable
private fun AdjustmentRow(state: ModelArState, actions: ModelArActions) {
    val steps = state.adjustment.steps(state, actions)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.adjustment == ModelAdjustment.PLACE) steps.forEach { RepeatButton(it, Modifier.weight(1f)) }
        else {
            RepeatButton(steps.first(), Modifier.weight(1f))
            Text(state.adjustment.value(state), color = Color.White, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(2f))
            RepeatButton(steps.last(), Modifier.weight(1f))
        }
    }
}

private fun ModelAdjustment.steps(state: ModelArState, actions: ModelArActions): List<MeasureAction> {
    val placement = state.placement
    // Read again at each step: the button repeats while it is held.
    fun change(how: ModelPlacement.() -> ModelPlacement) = actions.onAdjust(state.placement.how())
    return when (this) {
        ModelAdjustment.SIZE -> listOf(
            MeasureAction("Menor", "Diminuir a maquete", MeasureIcon.MINUS, enabled = ModelScale.smaller(placement.denominator) != null) {
                change { ModelScale.smaller(denominator)?.let { copy(denominator = it) } ?: this }
            },
            MeasureAction("Maior", "Aumentar a maquete", MeasureIcon.PLUS, enabled = ModelScale.larger(placement.denominator) != null) {
                change { ModelScale.larger(denominator)?.let { copy(denominator = it) } ?: this }
            })
        ModelAdjustment.HEIGHT -> listOf(
            MeasureAction("Descer", "Descer a maquete", MeasureIcon.MINUS) { change { raised(-step) } },
            MeasureAction("Subir", "Subir a maquete", MeasureIcon.PLUS) { change { raised(step) } })
        ModelAdjustment.TURN -> listOf(
            MeasureAction("Esquerda", "Girar para a esquerda", MeasureIcon.MINUS) { change { turned(-1.0) } },
            MeasureAction("Direita", "Girar para a direita", MeasureIcon.PLUS) { change { turned(1.0) } })
        ModelAdjustment.PLACE -> listOf(
            MeasureAction("←", "Mover para a esquerda") { actions.onNudge(-placement.step, 0.0) },
            MeasureAction("→", "Mover para a direita") { actions.onNudge(placement.step, 0.0) },
            MeasureAction("↑", "Mover para longe") { actions.onNudge(0.0, -placement.step) },
            MeasureAction("↓", "Mover para perto") { actions.onNudge(0.0, placement.step) })
    }
}

private fun ModelAdjustment.value(state: ModelArState): String = when (this) {
    ModelAdjustment.SIZE -> scaleText(state.placement) + state.ground?.let { (width, depth) ->
        "\n${sides(width * state.placement.scale, depth * state.placement.scale)}"
    }.orEmpty()
    ModelAdjustment.HEIGHT -> state.placement.up.let { if (abs(it) < .001) "Na superfície" else (if (it > 0) "+" else "−") + size(abs(it)) }
    ModelAdjustment.TURN -> "${state.placement.turnDegrees.roundToInt()}°"
    ModelAdjustment.PLACE -> ""
}

/** A step for a tap, and more of them while it is held. */
@Composable
private fun RepeatButton(item: MeasureAction, modifier: Modifier) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val action by rememberUpdatedState(item)
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        delay(HOLD_MILLIS)
        while (action.enabled) {
            action.action()
            delay(REPEAT_MILLIS)
        }
    }
    SecondaryButton(onClick = { action.action() }, enabled = item.enabled, interactionSource = touches,
        modifier = modifier.height(48.dp).semantics { contentDescription = item.description }) {
        Text(when (item.icon) { MeasureIcon.PLUS -> "+"; MeasureIcon.MINUS -> "−"; else -> item.label }, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PlaceButton(state: ModelArState, actions: ModelArActions, modifier: Modifier) =
    Button(onClick = actions.onPlace, enabled = state.frame.canPlace, modifier = modifier) { Text("Colocar aqui") }

private fun scaleText(placement: ModelPlacement) = "1:${placement.denominator.roundToInt()}"

private fun size(meters: Double) =
    if (meters < 1) String.format(PORTUGUESE, "%.1f cm", meters * 100) else String.format(PORTUGUESE, "%.2f m", meters)

private fun sides(width: Double, depth: Double) =
    if (maxOf(width, depth) < 1) String.format(PORTUGUESE, "%.0f × %.0f cm", width * 100, depth * 100)
    else String.format(PORTUGUESE, "%.1f × %.1f m", width, depth)

private fun centimeters(value: Double) = value.toString().removeSuffix(".0").replace('.', ',')

private val PORTUGUESE = Locale("pt", "BR")
private const val HOLD_MILLIS = 400L
private const val REPEAT_MILLIS = 60L
private const val WIDEST_SHEET_CM = 200.0
