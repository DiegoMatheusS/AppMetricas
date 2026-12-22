package br.com.medidor.app.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.PlanLandmarkAlignment
import br.com.medidor.app.domain.PlanRectification
import br.com.medidor.app.domain.PlanTool
import br.com.medidor.app.domain.SheetSize

private const val MAX_FLOORS = 6

/** A value with its own confirm button; [initial] is shown again whenever the saved value changes. */
@Composable
private fun MetersField(label: String, initial: String, action: String, enabled: (Double) -> Boolean = { true },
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

@Composable
internal fun ModelPanel(
    editor: PlanEditorState, view: OrbitView,
    allFloors: Boolean, onAllFloors: (Boolean) -> Unit, showLines: Boolean, onShowLines: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val floor = editor.floor
    var paperWidth by rememberSaveable(editor.projectId, editor.floorIndex, floor.imageFile) {
        mutableStateOf((floor.sheetWidthCm ?: 21.0).toString().removeSuffix(".0").replace('.', ','))
    }
    fun openAr(mode: String, widthCm: Float? = null) {
        context.startActivity(Intent(context, ArchitectArActivity::class.java).apply {
            putExtra(ArchitectArActivity.EXTRA_MODE, mode)
            widthCm?.let { putExtra(ArchitectArActivity.EXTRA_PAPER_WIDTH_CM, it) }
        })
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = allFloors, onClick = { onAllFloors(!allFloors) }, label = { Text("Todos os andares") })
            FilterChip(selected = showLines, onClick = { onShowLines(!showLines) }, label = { Text("Linhas") })
            SecondaryButton(onClick = view::reset) { Text("Recentralizar") }
            if (floor.calibrated) {
                Button(onClick = { openAr(ArchitectArActivity.MODE_TABLE) }) { Text("AR na mesa") }
            }
        }
        if (floor.calibrated) {
            val centimeters = positiveNumber(paperWidth)?.toFloat()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Meters("Folha (cm)", paperWidth, Modifier.weight(1f)) { paperWidth = it }
                Button(enabled = floor.imageFile != null && centimeters != null, onClick = {
                    openAr(ArchitectArActivity.MODE_PAPER, centimeters)
                }) { Text("AR no papel") }
            }
            Text("A realidade aumentada depende do ARCore no aparelho. No papel, use a folha impressa igual à " +
                "imagem e informe a largura dela.", style = MaterialTheme.typography.bodySmall)
        }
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
            SecondaryButton(onClick = { editor.open(PlanTool.RECOGNIZE) }) { Text("Reconhecer paredes") }
            SecondaryButton(onClick = { editor.open(PlanTool.PERSPECTIVE) }) { Text("Corrigir perspectiva") }
            FilterChip(selected = showMeasurements, onClick = { onShowMeasurements(!showMeasurements) },
                label = { Text("Mostrar cotas") })
        }
        Text("Trocar a planta deste andar", style = MaterialTheme.typography.titleSmall)
        PlanImportControls(editor, onScan)
    }
}

@Composable
internal fun FloorsPanel(editor: PlanEditorState) {
    val project = editor.project
    val floor = editor.floor
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            project.floors.forEachIndexed { index, item ->
                FilterChip(selected = index == editor.floorIndex, onClick = { editor.chooseFloor(index) },
                    label = { Text(item.title) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(enabled = project.floors.size < MAX_FLOORS, onClick = { editor.addFloor(copy = false) }) {
                Text("Novo andar")
            }
            SecondaryButton(enabled = project.floors.size < MAX_FLOORS, onClick = { editor.addFloor(copy = true) }) {
                Text("Duplicar este")
            }
        }
        MetersField("Pé-direito (m)", formatMeters(floor.wallHeightMeters), "Aplicar", enabled = { it <= 20 }) {
            editor.edit(floor.copy(wallHeightMeters = it))
        }
        if (project.floors.size > 1) FloorAlignment(editor)
    }
}

/** Places the upper floors over the ground floor in the model. */
@Composable
private fun FloorAlignment(editor: PlanEditorState) {
    val floor = editor.floor
    Text("Alinhar os andares", style = MaterialTheme.typography.titleSmall)
    Text("Marque os mesmos dois pontos em cada andar, como dois pilares.", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton(enabled = floor.imageFile != null, onClick = { editor.open(PlanTool.FIRST_LANDMARK) }) {
            Text(if (floor.alignmentPoint == null) "Marcar ponto 1" else "Ponto 1 ✓")
        }
        SecondaryButton(enabled = floor.imageFile != null, onClick = { editor.open(PlanTool.SECOND_LANDMARK) }) {
            Text(if (floor.secondAlignmentPoint == null) "Marcar ponto 2" else "Ponto 2 ✓")
        }
    }
    if (editor.floorIndex == 0) return
    val ground = editor.project.floors[0]
    val pose = PlanLandmarkAlignment.suggestedPose(ground, floor)
        ?.takeIf { it.offsetXMeters in -20.0..20.0 && it.offsetYMeters in -20.0..20.0 }
    val offset = PlanLandmarkAlignment.suggestedOffset(ground, floor)
        ?.takeIf { (x, y) -> x in -20.0..20.0 && y in -20.0..20.0 }
    if (pose != null) Button(onClick = {
        editor.edit(floor.copy(offsetXMeters = pose.offsetXMeters, offsetYMeters = pose.offsetYMeters,
            rotationDegrees = pose.rotationDegrees))
    }) { Text("Alinhar pelos 2 pontos") }
    else if (offset != null) Button(onClick = {
        editor.edit(floor.copy(offsetXMeters = offset.first, offsetYMeters = offset.second))
    }) { Text("Alinhar pelo ponto 1") }

    var x by remember(floor.offsetXMeters) { mutableStateOf(formatMeters(floor.offsetXMeters)) }
    var y by remember(floor.offsetYMeters) { mutableStateOf(formatMeters(floor.offsetYMeters)) }
    var turn by remember(floor.rotationDegrees) { mutableStateOf(formatMeters(floor.rotationDegrees)) }
    fun signed(text: String, limit: Double) =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in -limit..limit }
    val values = Triple(signed(x, 20.0), signed(y, 20.0), signed(turn, 180.0))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Meters("Direita (m)", x, Modifier.weight(1f)) { x = it }
        Meters("Abaixo (m)", y, Modifier.weight(1f)) { y = it }
        Meters("Giro (°)", turn, Modifier.weight(1f)) { turn = it }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton(enabled = values.toList().none { it == null }, onClick = {
            val (right, down, degrees) = values
            if (right != null && down != null && degrees != null)
                editor.edit(floor.copy(offsetXMeters = right, offsetYMeters = down, rotationDegrees = degrees))
        }) { Text("Aplicar posição") }
        SecondaryButton(onClick = {
            editor.edit(floor.copy(offsetXMeters = 0.0, offsetYMeters = 0.0, rotationDegrees = 0.0))
        }) { Text("Zerar") }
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
        ArchitectProjectControls(editor.manager, onChanged = editor::reload, onError = { editor.message = it })
        ProjectExportControls(editor.project, editor.manager)
        ArchitectBackupControls(editor.project, onRestored = editor::reload)
    }
}
