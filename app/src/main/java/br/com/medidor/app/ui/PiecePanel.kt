package br.com.medidor.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.medidor.app.domain.DoorLeaf
import br.com.medidor.app.domain.OpeningModel
import br.com.medidor.app.domain.OpeningType

private val WallStub = Color(0xFF14AD9C)

/** Doors and windows to drag to the walls, at the right of the plan and never over it. */
@Composable
internal fun PiecePanel(editor: PlanEditorState, hand: OpeningHand, view: PlanViewState) {
    // Without the panel nothing says when the finger leaves the screen.
    DisposableEffect(hand) { onDispose(hand::release) }
    Column(Modifier.width(72.dp).fillMaxHeight().background(Color(0xFF14251F)).padding(5.dp)
        .semantics { contentDescription = "Peças para colocar" }, Arrangement.spacedBy(5.dp)) {
        OpeningModel.entries.forEach { model ->
            PieceTile(model, hand.armed == model, onTap = { hand.arm(model); editor.message = null },
                onTake = { hand.take(model, it); editor.message = null }, onMove = hand::move,
                onDrop = { editor.drop(hand, view) }, onCancel = hand::release)
        }
    }
}

/** A tap chooses the piece for the next touch on the plan; dragging takes it straight to a wall. */
@Composable
private fun ColumnScope.PieceTile(
    model: OpeningModel, armed: Boolean, onTap: () -> Unit, onTake: (Offset) -> Unit,
    onMove: (Offset, Offset) -> Unit, onDrop: () -> Unit, onCancel: () -> Unit
) {
    val take by rememberUpdatedState(onTake)
    val move by rememberUpdatedState(onMove)
    val drop by rememberUpdatedState(onDrop)
    val cancel by rememberUpdatedState(onCancel)
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val ink = if (armed) Color(0xFF14251F) else Color(0xFFEAF3EC)
    Surface(onClick = onTap, shape = RoundedCornerShape(11.dp), color = if (armed) Color(0xFFC0F565) else Color(0xFF26392E),
        contentColor = ink, modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 84.dp)
            .semantics { contentDescription = model.description }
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
        Column(Modifier.fillMaxSize().padding(vertical = 3.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            // Everything shrinks together where the screen is short.
            Canvas(Modifier.fillMaxWidth().weight(1f).heightIn(max = 48.dp)) {
                val unit = minOf(size.width / 54, size.height / 46)
                val width = (if (model.piece.leaf == DoorLeaf.DOUBLE) 38 else 30) * unit
                val flat = model.piece.leaf == DoorLeaf.SLIDING || model.piece.type == OpeningType.WINDOW
                val low = size.height / 2 + if (flat) 0f else 16 * unit
                val from = Offset((size.width - width) / 2, low)
                val to = from + Offset(width, 0f)
                val stub = Offset(10 * unit, 0f)
                drawLine(if (armed) ink else WallStub, from - stub, from, 5 * unit)
                drawLine(if (armed) ink else WallStub, to, to + stub, 5 * unit)
                openingSymbol(model.piece.type, model.piece.swing, from, to, ink, 1.8f * unit)
            }
            Text(model.label, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
