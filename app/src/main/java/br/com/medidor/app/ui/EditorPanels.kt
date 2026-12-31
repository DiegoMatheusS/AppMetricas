package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanModel
import br.com.medidor.app.domain.PlanRectification
import br.com.medidor.app.domain.PlanTool
import br.com.medidor.app.domain.SheetSize

/** Meters from the middle of one plan to the middle of the other. */
private const val FARTHEST = 100.0

/** A value with its own confirm button; [initial] is shown again whenever the saved value changes. */
@Composable
internal fun MetersField(label: String, initial: String, action: String, enabled: (Double) -> Boolean = { true },
                        onApply: (Double) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    val value = positiveNumber(text)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Meters(label, text, Modifier.weight(1f)) { text = it }
        Button(enabled = value != null && enabled(value), onClick = { value?.let(onApply) }) { Text(action) }
    }
}

/** The distance starts empty until the user informs one: a default would become a wrong scale. */
@Composable
internal fun ScalePanel(editor: PlanEditorState) {
    val floor = editor.floor
    val known = if (floor.calibrated && editor.marks.isEmpty()) formatMeters(floor.knownMeters) else ""
    MetersField("Distância real (m)", known, "Aplicar",
        enabled = { editor.marks.size == 2 || editor.marks.isEmpty() && floor.calibrated }, onApply = editor::calibrate)
}

@Composable
internal fun PerspectivePanel(editor: PlanEditorState, bitmap: Bitmap) {
    var width by rememberSaveable { mutableStateOf("21") }
    var height by rememberSaveable { mutableStateOf("29,7") }
    var confirm by remember { mutableStateOf(false) }
    val w = positiveNumber(width) ?: 0.0
    val h = positiveNumber(height) ?: 0.0
    fun rectify() {
        try {
            val corrected = PlanBitmapRectifier.rectify(bitmap, editor.marks, w, h)
            try { editor.replaceImage(corrected, SheetSize(w, h)) } finally { corrected.recycle() }
        } catch (e: Exception) {
            editor.message = "Não foi possível corrigir a perspectiva: ${e.localizedMessage}"
        }
    }
    if (confirm) ReplacePlanDialog(editor.floor, onConfirm = { confirm = false; rectify() }, onDismiss = { confirm = false })
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Meters("Largura da folha (cm)", width, Modifier.weight(1f)) { width = it }
            Meters("Altura da folha (cm)", height, Modifier.weight(1f)) { height = it }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = PlanRectification.targetSize(editor.marks, bitmap.width, bitmap.height, w, h) != null,
                onClick = { if (editor.floor.hasMarks) confirm = true else rectify() }) { Text("Corrigir") }
            SecondaryButton(enabled = editor.marks.isNotEmpty(), onClick = editor::removeMark) { Text("Desfazer canto") }
            SecondaryButton(onClick = { editor.open(PlanTool.PLAN) }) { Text("Cancelar") }
        }
    }
}

/** How the model is shown. None of it changes the project. */
@Stable
internal class ModelOptions(allFloors: Boolean = true, lines: Boolean = true, finish: ModelFinish = ModelFinish.PAPER) {
    var allFloors by mutableStateOf(allFloors)
    var lines by mutableStateOf(lines)
    var finish by mutableStateOf(finish)

    companion object {
        val Saver = listSaver<ModelOptions, Any>({ listOf(it.allFloors, it.lines, it.finish.name) },
            { (allFloors, lines, finish) -> ModelOptions(allFloors as Boolean, lines as Boolean, ModelFinish.valueOf(finish as String)) })
    }
}

/** What is done with the finished model, and then everything that changes how it looks, each with its own button. */
@Composable
internal fun ModelPanel(editor: PlanEditorState, view: OrbitView, options: ModelOptions, onDeleteFloor: () -> Unit) {
    val floor = editor.floor
    var height by remember(editor.floorIndex) { mutableStateOf(false) }
    val camera = cameraAction(editor)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MeasurementToolRow(listOf(camera.copy(label = "Ver na câmera (AR)"), exportAction(editor)), columns = 2)
        if (height) WallHeightField(editor)
        MeasurementToolRow(listOfNotNull(
            MeasureAction("Escala", "Ajustar o tamanho", MeasureIcon.RULER) { editor.open(PlanTool.SCALE) },
            MeasureAction("Altura", "Altura das paredes", MeasureIcon.HEIGHT, selected = height) { height = !height },
            MeasureAction("Cores", "Cores da maquete", MeasureIcon.PALETTE) {
                options.finish = options.finish.next
                editor.message = "Cores: ${options.finish.label}."
            },
            MeasureAction("Linhas", "Mostrar as linhas", MeasureIcon.EDGES, selected = options.lines) { options.lines = !options.lines },
            MeasureAction("Centro", "Recentralizar", MeasureIcon.RESET, action = view::reset),
            MeasureAction("Andares", "Mostrar todos os andares", MeasureIcon.FLOORS, selected = options.allFloors) {
                options.allFloors = !options.allFloors
                editor.message = if (options.allFloors) "Todos os andares juntos." else "Só o ${floor.title}."
            }.takeIf { editor.project.floors.size > 1 },
            MeasureAction("Posição", "Posição do andar", MeasureIcon.MOVE, action = editor::openPosition).takeIf { editor.floorIndex > 0 }
        ), columns = if (editor.floorIndex > 0) 7 else if (editor.project.floors.size > 1) 6 else 5)
        if (editor.project.floors.size > 1) MeasurementToolRow(listOf(
            MeasureAction("Alinhar andares", "Alinhar andares", MeasureIcon.AUTO, selected = editor.looseFloor != null) { editor.align() },
            MeasureAction("Excluir andar", icon = MeasureIcon.DELETE, action = onDeleteFloor)
        ), columns = 2)
    }
}

@Composable
internal fun cameraAction(editor: PlanEditorState): MeasureAction {
    val context = LocalContext.current
    return MeasureAction("Câmera", "Ver na câmera (AR)", MeasureIcon.PHOTO, selected = true, enabled = PlanModel.exists(editor.project)) {
        context.startActivity(ArchitectArActivity.intent(context))
    }
}

internal fun exportAction(editor: PlanEditorState) =
    MeasureAction("Exportar", "Exportar", MeasureIcon.SAVE) { editor.open(PlanTool.EXPORT) }

@Composable
private fun WallHeightField(editor: PlanEditorState) = editor.floor.let { floor ->
    MetersField("Pé-direito (m)", formatMeters(floor.wallHeightMeters), "Aplicar", enabled = { it <= 20 }) {
        editor.edit(floor.copy(wallHeightMeters = it))
    }
}

/** Image of the current floor: where it comes from and what can be read from it. */
@Composable
internal fun PlanPanel(editor: PlanEditorState, view: PlanViewState, hasImage: Boolean, onScan: () -> Unit,
                       showMeasurements: Boolean, onShowMeasurements: (Boolean) -> Unit) {
    if (!hasImage) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlanZoomControls(view)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(onClick = { editor.open(PlanTool.RECOGNIZE) }) { Text("Analisar planta") }
            SecondaryButton(onClick = { editor.open(PlanTool.PERSPECTIVE) }) { Text("Corrigir perspectiva") }
            FilterChip(selected = showMeasurements, onClick = { onShowMeasurements(!showMeasurements) },
                label = { Text("Mostrar cotas") })
        }
        Text("Trocar a planta deste andar", style = MaterialTheme.typography.titleSmall)
        PlanImportControls(editor, onScan)
    }
}

@Composable
internal fun FloorsPanel(editor: PlanEditorState, onNewFloor: () -> Unit, onDeleteFloor: () -> Unit) {
    val project = editor.project
    val floor = editor.floor
    val free = project.floors.size < ArchitectPlan.MAX_FLOORS
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = free, onClick = onNewFloor) { Text("Escanear mais um andar") }
            if (project.floors.size > 1)
                SecondaryButton(enabled = floor.walls.isNotEmpty(), onClick = { editor.open(PlanTool.STAIR) }) { Text("Marcar a escada") }
            SecondaryButton(enabled = free, onClick = { editor.addFloor(copy = true) }) { Text("Repetir este andar") }
            SecondaryButton(enabled = free, onClick = { if (editor.canAddFloor()) editor.addFloor(copy = false) }) {
                Text("Andar de PDF, DXF ou cômodo")
            }
            if (editor.floorIndex > 0) SecondaryButton(onClick = editor::openPosition) { Text("Posição sobre o de baixo") }
            if (project.floors.size > 1) {
                SecondaryButton(enabled = floor.walls.isNotEmpty(), onClick = { editor.askFront() }) { Text("Marcar a frente") }
                SecondaryButton(onClick = onDeleteFloor) { Text("Excluir andar") }
            }
        }
        WallHeightField(editor)
    }
}

/** Starts at the open floor, but any other can be chosen: the one to delete is not always the one being seen. */
@Composable
internal fun DeleteFloorDialog(floors: List<PlanFloor>, open: Int, onDelete: (Int) -> Unit, onClose: () -> Unit) {
    var chosen by remember { mutableStateOf(open) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Excluir ${floors[chosen].title}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    floors.forEachIndexed { index, floor ->
                        FilterChip(selected = index == chosen, onClick = { chosen = index }, label = { Text(floor.title) })
                    }
                }
                Text("A planta, as paredes, as portas e as janelas deste andar saem do projeto. " +
                    "Desfazer traz o andar de volta enquanto o editor estiver aberto.")
            }
        },
        confirmButton = { TextButton(onClick = { onDelete(chosen) }) { Text("Excluir", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } }
    )
}

internal fun positionActions(editor: PlanEditorState) = listOf(
    MeasureAction("Girar", "Girar o andar um quarto de volta", MeasureIcon.TURN) { editor.turnOverBelow() },
    MeasureAction("Escada", "Marcar a escada", MeasureIcon.POINT) { editor.open(PlanTool.STAIR) },
    MeasureAction("Encaixar", "Encaixar sobre o andar de baixo", MeasureIcon.AUTO) { editor.join() },
    MeasureAction("Ver 3D", "Ver os andares em 3D", MeasureIcon.MODEL, selected = true) { editor.open(PlanTool.MODEL) }
)

/** For a plan where the stairs were not found, or something else was taken for them. */
@Composable
internal fun StairPanel(editor: PlanEditorState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton(enabled = editor.floor.stair != null, onClick = editor::removeStair) { Text("Tirar a escada") }
        SecondaryButton(onClick = { editor.open(PlanTool.MODEL) }) { Text("Ver 3D") }
    }
}

/** The exact place of a floor over the one below it. */
@Composable
internal fun PositionPanel(editor: PlanEditorState) {
    val floor = editor.floor
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MeasurementToolRow(positionActions(editor), columns = 4)
        var x by remember(floor.offsetXMeters) { mutableStateOf(formatMeters(floor.offsetXMeters)) }
        var y by remember(floor.offsetYMeters) { mutableStateOf(formatMeters(floor.offsetYMeters)) }
        var turn by remember(floor.rotationDegrees) { mutableStateOf(formatMeters(floor.rotationDegrees)) }
        fun signed(text: String, limit: Double) =
            text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in -limit..limit }
        val right = signed(x, FARTHEST)
        val down = signed(y, FARTHEST)
        val degrees = signed(turn, 180.0)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Meters("Direita (m)", x, Modifier.weight(1f)) { x = it }
            Meters("Abaixo (m)", y, Modifier.weight(1f)) { y = it }
            Meters("Giro (°)", turn, Modifier.weight(1f)) { turn = it }
            Button(enabled = right != null && down != null && degrees != null, onClick = {
                if (right != null && down != null && degrees != null)
                    editor.moveByHand(floor.copy(offsetXMeters = right, offsetYMeters = down, rotationDegrees = degrees))
            }) { Text("OK") }
        }
    }
}

@Composable
internal fun ProjectPanel(editor: PlanEditorState) {
    val floor = editor.floor
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FloorPlanMath.totalWallMeters(floor)?.let { total ->
            val rooms = editor.rooms
            Text("${floor.title}: ${floor.walls.size} paredes, ${formatMeters(total)} m no total." +
                (if (rooms.all.isEmpty()) "" else " Cômodos: ${rooms.all.size}, ${formatMeters(rooms.totalM2)} m².") +
                " Medidas estimadas pela imagem.",
                style = MaterialTheme.typography.bodySmall)
        }
        editor.areaText()?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        ArchitectProjectControls(editor.manager, onChanged = editor::reload, onError = { editor.message = it })
        ArchitectBackupControls(editor.project, onRestored = editor::reload)
    }
}
