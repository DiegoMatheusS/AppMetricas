package br.com.medidor.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.medidor.app.data.RoomScan
import br.com.medidor.app.data.RoomScanStore
import br.com.medidor.app.data.SavedRoomScan
import br.com.medidor.app.domain.DxfDrawingUnit
import br.com.medidor.app.domain.DxfWallImport
import br.com.medidor.app.domain.PlanDxf
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanTool
import br.com.medidor.app.domain.ScanText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Work that a new image would erase. */
internal val PlanFloor.hasMarks: Boolean
    get() = walls.isNotEmpty() || openings.isNotEmpty() || referenceStart != null || referenceEnd != null ||
        alignmentPoint != null || secondAlignmentPoint != null

@Composable
internal fun ReplacePlanDialog(floor: PlanFloor, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Trocar a planta de ${floor.title}?") },
        text = { Text("A escala, as paredes, as portas, as janelas, os nomes dos cômodos e os pontos de " +
            "alinhamento deste andar serão apagados, porque foram marcados sobre a imagem atual.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Trocar e apagar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

private data class PdfChoice(val uri: Uri, val pages: Int)

/** Brings the plan of the current floor from the camera or from a document on the phone. */
@Composable
internal fun PlanImportControls(editor: PlanEditorState, onScan: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pdf by remember { mutableStateOf<PdfChoice?>(null) }
    var dxf by remember { mutableStateOf<ImportedDxf?>(null) }
    var rooms by remember { mutableStateOf<List<SavedRoomScan>?>(null) }

    fun load(failure: String, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { work() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { editor.message = "$failure: ${e.localizedMessage}" }
            finally { busy = false }
        }
    }
    val openImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) load("Não foi possível importar a imagem") {
            editor.replaceImage(withContext(Dispatchers.IO) { SampledPhotos.fromUri(context.contentResolver, uri) })
        }
    }
    val openPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load("Não foi possível abrir o PDF") {
            val pages = withContext(Dispatchers.IO) { ArchitectDocumentImport.pageCount(context.contentResolver, uri) }
            require(pages > 0) { "o arquivo não tem páginas." }
            pdf = PdfChoice(uri, pages)
        }
    }
    val openDxf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load("Não foi possível abrir o DXF") {
            dxf = withContext(Dispatchers.IO) { ArchitectDocumentImport.readDxf(context.contentResolver, uri) }
        }
    }
    fun choose(action: () -> Unit) { if (editor.floor.hasMarks) waiting = action else action() }

    waiting?.let { action ->
        ReplacePlanDialog(editor.floor, onConfirm = { waiting = null; action() }, onDismiss = { waiting = null })
    }
    pdf?.let { choice ->
        PdfPageDialog(choice.pages, onDismiss = { pdf = null }) { page ->
            pdf = null
            load("Não foi possível importar a página") {
                val image = withContext(Dispatchers.IO) {
                    ArchitectDocumentImport.pdfPage(context.contentResolver, choice.uri, page - 1)
                }
                try { editor.replaceImage(image) } finally { image.recycle() }
            }
        }
    }
    dxf?.let { drawing ->
        DxfImportDialog(drawing, onDismiss = { dxf = null }) { layer, unit ->
            dxf = null
            load("Não foi possível importar o DXF") { editor.importDxf(drawing, layer, unit) }
        }
    }
    rooms?.let { saved ->
        RoomChoiceDialog(saved, onDismiss = { rooms = null }) { scan ->
            rooms = null
            load("Não foi possível usar o cômodo") {
                val current = editor.floor
                val next = withContext(Dispatchers.IO) { ScannedRooms.floor(editor.storage, scan, current) }
                if (editor.edit(next)) editor.open(PlanTool.starting(next))
            }
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !busy, onClick = onScan) { Text("Escanear") }
        SecondaryButton(enabled = !busy, onClick = { choose { openImage.launch("image/*") } }) { Text("Imagem") }
        SecondaryButton(enabled = !busy, onClick = { choose { openPdf.launch(arrayOf("application/pdf")) } }) { Text("PDF") }
        SecondaryButton(enabled = !busy, onClick = {
            choose { openDxf.launch(arrayOf("application/dxf", "image/vnd.dxf", "application/octet-stream", "text/plain")) }
        }) { Text("DXF") }
        SecondaryButton(enabled = !busy, onClick = {
            choose {
                load("Não foi possível abrir os cômodos") {
                    rooms = withContext(Dispatchers.IO) { RoomScanStore(context.applicationContext).list() }
                }
            }
        }) { Text("Cômodo 3D") }
    }
    if (busy) Text("Abrindo arquivo…", style = MaterialTheme.typography.bodySmall)
}

private fun PlanEditorState.importDxf(drawing: ImportedDxf, layer: String?, unit: DxfDrawingUnit?) {
    val converted = layer?.let { DxfWallImport.convert(drawing.lines, drawing.layout, it, requireNotNull(unit)) }
    val image = ArchitectDocumentImport.renderDxf(drawing)
    try {
        val name = storage.saveImage(image)
        val next = floor.copy(
            imageFile = name, imageWidth = image.width, imageHeight = image.height,
            referenceStart = converted?.referenceStart, referenceEnd = converted?.referenceEnd,
            knownMeters = converted?.referenceMeters ?: floor.knownMeters,
            walls = converted?.walls ?: emptyList(), openings = emptyList(),
            alignmentPoint = null, secondAlignmentPoint = null, sheetWidthCm = null, scaleEstimated = false, roomNames = emptyList()
        )
        if (edit(next)) open(PlanTool.starting(next))
    } finally { image.recycle() }
}

@Composable
private fun PdfPageDialog(pages: Int, onDismiss: () -> Unit, onChoose: (Int) -> Unit) {
    var text by remember { mutableStateOf("1") }
    val page = text.toIntOrNull()?.takeIf { it in 1..pages }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Escolher página da planta") },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Página (1 a $pages)") },
                isError = page == null, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        },
        confirmButton = { TextButton(enabled = page != null, onClick = { page?.let(onChoose) }) { Text("Importar página") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun DxfImportDialog(drawing: ImportedDxf, onDismiss: () -> Unit, onImport: (String?, DxfDrawingUnit?) -> Unit) {
    val layers = remember(drawing) {
        DxfWallImport.layers(drawing.lines).toList().sortedByDescending { (name, _) -> name == PlanDxf.WALL_LINES }.toMap()
    }
    // A drawing exported by this app comes back ready to confirm.
    var layer by remember { mutableStateOf(PlanDxf.WALL_LINES.takeIf { it in layers }) }
    var unit by remember { mutableStateOf(drawing.unit) }
    val count = layer?.let { layers[it] } ?: 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Importar desenho DXF") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${drawing.lines.size} linhas no desenho. Escolha a camada que contém somente as paredes, " +
                    "ou use o desenho apenas como imagem.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = layer == null, onClick = { layer = null }, label = { Text("Só imagem") })
                    layers.forEach { (name, lines) ->
                        FilterChip(selected = layer == name, onClick = { layer = name }, label = { Text("$name ($lines)") })
                    }
                }
                if (layer != null) {
                    Text("Unidade usada no desenho. Confira se o tamanho faz sentido.",
                        style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DxfDrawingUnit.entries.forEach { choice ->
                            FilterChip(selected = unit == choice, onClick = { unit = choice }, label = { Text(choice.label) })
                        }
                    }
                    unit?.let { drawing.layout.meters(it) }?.let { (width, height) ->
                        Text("O desenho inteiro fica com ${formatMeters(width)} m de largura e ${formatMeters(height)} m de altura.")
                    }
                    if (count > DxfWallImport.MAX_WALLS) Text("Esta camada tem $count linhas e o limite é " +
                        "${DxfWallImport.MAX_WALLS} paredes. Escolha outra.", color = MaterialTheme.colorScheme.error)
                    else Text("Todas as $count linhas viram paredes. Cotas e móveis na mesma camada também.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = layer == null || unit != null && count in 1..DxfWallImport.MAX_WALLS,
                onClick = { onImport(layer, unit) }) { Text("Importar desenho") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

/** Rooms measured in the 3D scanner, newest first. */
@Composable
private fun RoomChoiceDialog(rooms: List<SavedRoomScan>, onDismiss: () -> Unit, onChoose: (RoomScan) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Usar um cômodo escaneado") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (rooms.isEmpty()) "Nenhum cômodo salvo ainda. No início do app, abra Scanner 3D > Cômodo e marque os cantos."
                    else "As paredes e o pé-direito vêm com as medidas da câmera.")
                rooms.forEach { (id, scan) ->
                    key(id) {
                        SecondaryButton(onClick = { onChoose(scan) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(scan.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(ScanText.summary(scan.shape), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (rooms.isEmpty()) "Entendi" else "Cancelar") } }
    )
}
