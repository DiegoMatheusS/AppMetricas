package br.com.medidor.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.medidor.app.domain.DoorLeaf
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.OpeningModel
import br.com.medidor.app.domain.OpeningPiece
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanOpening
import br.com.medidor.app.domain.hingeSwapped
import br.com.medidor.app.domain.sideSwapped
import br.com.medidor.app.domain.typeSwapped

private val OnDock = Color(0xFFEAF3EC)
private val WallStub = Color(0xFF14AD9C)
private val PaletteHeight = 76.dp

/** Sizes of an opening as they are being typed, until they are applied. */
@Stable
private class OpeningDraft(private val floor: PlanFloor, private val opening: PlanOpening) {
    /** From the marked corner of the wall to the nearest side of the opening. */
    var distance by mutableStateOf(formatMeters(FloorPlanMath.openingRange(floor, opening)?.start ?: 0.0))
    var width by mutableStateOf(formatMeters(opening.widthMeters))
    var height by mutableStateOf(formatMeters(opening.heightMeters))
    var sill by mutableStateOf(formatMeters(opening.sillMeters))

    /** Null while a text is not a number. */
    fun opening(): PlanOpening? {
        val length = FloorPlanMath.wallLengthMeters(floor, floor.walls[opening.wallIndex]) ?: return null
        val size = number(width) ?: return null
        // Two decimals can place the side a few millimeters past the end of the wall.
        val start = (number(distance) ?: return null).let { if (it + size - length in 0.0..0.01) length - size else it }
        return opening.copy(centerFraction = (start + size / 2) / length, widthMeters = size,
            sillMeters = number(sill) ?: return null, heightMeters = number(height) ?: return null)
    }

    private fun number(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** Pieces to drag to the walls, and what can change in the one that is selected on the plan. */
@Composable
internal fun OpeningPanel(editor: PlanEditorState, hand: OpeningHand, view: PlanViewState) {
    val floor = editor.floor
    val selected = hand.selected(floor)
    val door = selected?.takeIf { it.type == OpeningType.DOOR }
    var draft by remember(selected) { mutableStateOf<OpeningDraft?>(null) }
    fun change(next: PlanOpening?) {
        if (selected == null || next == null || !FloorPlanMath.canAddOpening(floor.copy(openings = floor.openings - selected), next))
            editor.message = "Não cabe aí. Confira as medidas, o pé-direito e as outras aberturas dessa parede."
        else {
            editor.put(next, selected, hand)
            draft = null
        }
    }
    // Without the panel nothing says when the finger leaves the screen.
    DisposableEffect(hand) { onDispose(hand::release) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The sizes take the place of the pieces, so that the plan above stays still.
        Row(Modifier.height(PaletteHeight), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            draft?.let { OpeningSizes(it, withSill = door == null) } ?: OpeningModel.entries.forEach { model ->
                PaletteTile(model, hand.armed == model, Modifier.weight(1f), onTap = { hand.arm(model); editor.message = null },
                    onTake = { hand.take(model, it); editor.message = null }, onMove = hand::move,
                    onDrop = { editor.drop(hand, view) }, onCancel = hand::release)
            }
        }
        MeasurementToolRow(listOf(
            MeasureAction("Espelhar", "Trocar o lado da dobradiça", MeasureIcon.SWAP,
                enabled = door != null && (door.swing == null || door.swing.leaf == DoorLeaf.SINGLE)) { change(selected?.hingeSwapped()) },
            MeasureAction("Virar", "Abrir para o outro lado da parede", MeasureIcon.FLIP,
                enabled = door != null && door.swing?.leaf != DoorLeaf.SLIDING) { change(selected?.sideSwapped()) },
            if (selected == null || door != null) MeasureAction("Trocar", "Trocar porta por janela", MeasureIcon.WINDOW,
                enabled = door != null) { change(door?.typeSwapped()) }
            else MeasureAction("Trocar", "Trocar janela por porta", MeasureIcon.DOOR) { change(selected.typeSwapped()) },
            draft?.let { typed -> MeasureAction("Aplicar", "Aplicar medidas", MeasureIcon.DONE, selected = true) { change(typed.opening()) } }
                ?: MeasureAction("Medidas", "Medidas da porta ou janela", MeasureIcon.RULER, enabled = selected != null) {
                    draft = selected?.let { OpeningDraft(floor, it) }
                    editor.message = "A distância do canto é contada a partir do quadrado marcado na parede."
                },
            MeasureAction("Excluir", "Excluir porta ou janela", MeasureIcon.DELETE, enabled = selected != null) {
                selected?.let { editor.edit(floor.copy(openings = floor.openings - it)) }
            },
            MeasureAction("Desfazer", icon = MeasureIcon.UNDO, enabled = editor.walls.canUndo) { editor.edit(editor.walls.undo(floor)) }
        ), columns = 6)
    }
}

/** A tap chooses the piece for the next touch on the plan; dragging takes it straight to a wall. */
@Composable
private fun PaletteTile(
    model: OpeningModel, armed: Boolean, modifier: Modifier, onTap: () -> Unit, onTake: (Offset) -> Unit,
    onMove: (Offset, Offset) -> Unit, onDrop: () -> Unit, onCancel: () -> Unit
) {
    val take by rememberUpdatedState(onTake)
    val move by rememberUpdatedState(onMove)
    val drop by rememberUpdatedState(onDrop)
    val cancel by rememberUpdatedState(onCancel)
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val ink = if (armed) Color(0xFF14251F) else OnDock
    Surface(onClick = onTap, shape = RoundedCornerShape(11.dp), color = if (armed) Color(0xFFC0F565) else Color(0xFF26392E),
        contentColor = ink, modifier = modifier.height(PaletteHeight).semantics { contentDescription = model.description }
            .onGloballyPositioned { place = it }
            .pointerInput(model) {
                var start = Offset.Zero
                fun root(position: Offset) = place?.takeIf { it.isAttached }?.localToRoot(position) ?: position
                detectDragGestures(
                    onDragStart = { start = root(it); take(start) },
                    onDragEnd = { drop() }, onDragCancel = { cancel() }
                ) { change, _ ->
                    change.consume()
                    move(root(change.position), start)
                }
            }) {
        Column(Modifier.fillMaxSize().padding(2.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Canvas(Modifier.size(50.dp, 46.dp)) {
                val double = model.piece.leaf == DoorLeaf.DOUBLE
                val width = (if (double) 38 else 30).dp.toPx()
                val low = if (model.piece.leaf == DoorLeaf.SLIDING || model.piece.type == OpeningType.WINDOW) size.height / 2 else size.height * .84f
                val from = Offset((size.width - width) / 2, low)
                val to = from + Offset(width, 0f)
                drawLine(if (armed) ink else WallStub, Offset(0f, low), from, 5.dp.toPx())
                drawLine(if (armed) ink else WallStub, to, Offset(size.width, low), 5.dp.toPx())
                openingSymbol(model.piece.type, model.piece.swing, from, to, ink, 1.8f.dp.toPx())
            }
            Text(model.label, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RowScope.OpeningSizes(draft: OpeningDraft, withSill: Boolean) {
    Meters("Do canto", draft.distance, Modifier.weight(1f)) { draft.distance = it }
    Meters("Largura", draft.width, Modifier.weight(1f)) { draft.width = it }
    Meters("Altura", draft.height, Modifier.weight(1f)) { draft.height = it }
    if (withSill) Meters("Peitoril", draft.sill, Modifier.weight(1f)) { draft.sill = it }
}

/**
 * The piece above the finger while no wall holds it, in the size it will have on the plan. Fills the screen over
 * everything else, and the finger feels when a wall pulls it.
 */
@Composable
internal fun HeldOpeningLayer(hand: OpeningHand, view: PlanViewState, floor: PlanFloor) {
    val held = hand.held ?: return
    val snapped = hand.target(floor, view)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(snapped?.wallIndex) { if (snapped != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        if (snapped == null) {
            val width = (held.piece.widthMeters * (FloorPlanMath.pixelsPerMeter(floor) ?: 0.0)).toFloat() * view.scale
            heldOpening(held.piece, held.middle - origin, width.coerceIn(30.dp.toPx(), size.width / 2))
        }
    }
}

private fun DrawScope.heldOpening(piece: OpeningPiece, middle: Offset, width: Float) {
    val from = middle - Offset(width / 2, 0f)
    val to = middle + Offset(width / 2, 0f)
    // White around the lines: it can be over the plan or over the dark dock.
    listOf(Color.White to 5.dp.toPx(), openingColor(piece.type) to 0f).forEach { (color, more) ->
        drawLine(color, from, to, 5.dp.toPx() + more, StrokeCap.Round)
        if (piece.type == OpeningType.DOOR) openingSymbol(piece.type, piece.swing, from, to, color, 2.5f.dp.toPx() + more)
    }
}

internal fun openingHint(floor: PlanFloor, hand: OpeningHand, view: PlanViewState): String {
    val held = hand.held
    val opening = hand.selected(floor)
    return when {
        held != null && hand.target(floor, view) != null -> "Solte para colocar aqui."
        held?.from != null -> "Leve até a parede certa. Solte longe das paredes para retirar da planta."
        held != null -> "Leve até uma parede. Perto dela, encaixa sozinha."
        hand.armed != null -> "Toque na parede onde ela fica, ou arraste até lá."
        opening != null -> "${opening.type.label} de ${formatMeters(opening.widthMeters)} m. Segure nela para tirar da parede e mover."
        else -> "Arraste uma porta ou janela até a parede. Para mover uma que já está na planta, segure nela."
    }
}

@Composable
internal fun Meters(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label, maxLines = 1) },
        modifier = modifier, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}
