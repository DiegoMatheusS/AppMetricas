package br.com.medidor.app.ui

import android.app.Activity
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.medidor.app.data.ObjectScanStore
import br.com.medidor.app.data.SavedObjectScan
import br.com.medidor.app.domain.ObjectScanCoverage
import br.com.medidor.app.domain.ObjectScanResult
import br.com.medidor.app.domain.ObjectScanText
import br.com.medidor.app.domain.PlyExporter
import br.com.medidor.app.domain.PointCloudRaster
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val cardShape = RoundedCornerShape(18.dp)

/** Saved live scans, the button that starts a new one, and the detail of the selected object. */
@Composable
internal fun ObjectScanScreen(openId: String?, onOpen: (String?) -> Unit, onUsePhotos: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ObjectScanStore(context.applicationContext) }
    var scans by remember { mutableStateOf(emptyList<SavedObjectScan>()) }
    var revision by remember { mutableIntStateOf(0) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(revision) {
        scans = withContext(Dispatchers.IO) { store.list() }
        if (openId != null && scans.none { it.id == openId }) onOpen(null)
    }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        problem = result.data?.getStringExtra(ObjectScanActivity.EXTRA_PROBLEM)
        if (result.resultCode == Activity.RESULT_OK) {
            onOpen(result.data?.getStringExtra(ObjectScanActivity.EXTRA_SCAN_ID))
            revision++
        }
    }
    val open = scans.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { onOpen(null) }
        ObjectScanDetail(open, store, onChanged = { revision++ }, onClose = { onOpen(null) })
        return
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(shape = cardShape, colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Medir um objeto em 3D", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("Aponte para o objeto e dê a volta nele. O app mostra comprimento, largura e altura ao vivo.")
                val full = scans.size >= ObjectScanStore.MAX_SCANS
                Button(onClick = { scanner.launch(ObjectScanActivity.intent(context)) }, enabled = !full,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Escanear objeto") }
                if (full) Text("Limite de ${ObjectScanStore.MAX_SCANS} objetos atingido. Exclua um para continuar.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        problem?.let { message ->
            Card(shape = cardShape) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(message)
                    TextButton(onClick = { problem = null; onUsePhotos() }) {
                        Text("Usar o modo Por fotos", color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        if (scans.isEmpty()) {
            Text("Para uma boa medida", style = MaterialTheme.typography.titleMedium)
            Text("• Objetos entre 30 cm e 2 m, apoiados no chão ou na mesa.\n" +
                "• Deixe um espaço livre em volta, longe da parede.\n" +
                "• Use boa luz. Vidro, espelho e metal brilhante falham.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("Objetos salvos", style = MaterialTheme.typography.titleMedium)
            scans.forEach { scan -> ObjectScanRow(scan) { onOpen(scan.id) } }
        }
    }
}

@Composable
private fun ObjectScanRow(scan: SavedObjectScan, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clip(cardShape).clickable(onClick = onClick), shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(scan.info.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ObjectScanText.summary(scan.info.box), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Abrir", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ObjectScanDetail(scan: SavedObjectScan, store: ObjectScanStore, onChanged: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember(scan.id) { mutableStateOf<ObjectScanResult?>(null) }
    var unreadable by remember(scan.id) { mutableStateOf(false) }
    var feedback by remember(scan.id) { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(scan.id) {
        result = withContext(Dispatchers.IO) { store.read(scan.id) }
        unreadable = result == null
    }
    val export = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val model = result
        if (uri != null && model != null) scope.launch {
            feedback = try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri) ?: error("O arquivo não pôde ser criado.")
                    output.bufferedWriter().use { PlyExporter.write(model, it) }
                }
                "Pontos 3D exportados em metros (arquivo PLY)."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { "Falha ao exportar: ${e.localizedMessage}" }
        }
    }
    if (renaming) RenameDialog(scan.info.name, onDismiss = { renaming = false }) { name ->
        renaming = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.rename(scan.id, name) }
                onChanged()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { feedback = "Não foi possível renomear: ${e.localizedMessage}" }
        }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Excluir este objeto?") },
        text = { Text("As medidas e os pontos 3D serão apagados do aparelho.") },
        confirmButton = { TextButton(onClick = {
            deleting = false
            store.delete(scan.id)
            onChanged()
            onClose()
        }) { Text("Excluir", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleting = false }) {
            Text("Cancelar", color = MaterialTheme.colorScheme.onSurface)
        } }
    )
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(scan.info.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(remember(scan.info.createdAt) {
                    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR")).format(Date(scan.info.createdAt))
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Measure("Comprimento", scan.info.box.length, Modifier.weight(1f))
                Measure("Largura", scan.info.box.width, Modifier.weight(1f))
                Measure("Altura", scan.info.box.height, Modifier.weight(1f))
            }
            result?.let { PointCloudPreview(it) }
            if (unreadable) Text("Não foi possível abrir os pontos 3D deste objeto. As medidas acima continuam válidas.")
            Text(buildString {
                append("Medida estimada. ${scan.info.sidesSeen} de ${ObjectScanCoverage.SIDES} lados filmados")
                append(if (scan.info.seenFromAbove) ", com a parte de cima." else ", sem a parte de cima.")
                if (scan.info.sidesSeen < ObjectScanCoverage.SIDES) append(" Uma volta completa melhora o resultado.")
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { renaming = true }, modifier = Modifier.weight(1f)) {
                    Text("Renomear", color = MaterialTheme.colorScheme.onSurface)
                }
                OutlinedButton(onClick = { deleting = true }, modifier = Modifier.weight(1f)) {
                    Text("Excluir", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            feedback?.let { Text(it, fontWeight = FontWeight.Medium) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Text("Ver todos", color = MaterialTheme.colorScheme.onSurface)
                }
                Button(enabled = result != null, onClick = { feedback = null; export.launch("objeto-3d.ply") },
                    modifier = Modifier.weight(1.4f).heightIn(min = 52.dp)) { Text("Exportar 3D") }
            }
        }
    }
}

@Composable
private fun Measure(label: String, meters: Double, modifier: Modifier) {
    Card(modifier, shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Text(ObjectScanText.length(meters), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renomear objeto") },
        text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text("Nome") }) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name) }) {
            Text("Salvar", color = MaterialTheme.colorScheme.onSurface)
        } },
        dismissButton = { TextButton(onClick = onDismiss) {
            Text("Cancelar", color = MaterialTheme.colorScheme.onSurface)
        } }
    )
}

/** Coloured points; drag to turn and pinch to zoom. */
@Composable
private fun PointCloudPreview(result: ObjectScanResult) {
    var yaw by remember(result) { mutableFloatStateOf(.7f) }
    var elevation by remember(result) { mutableFloatStateOf(.45f) }
    var zoom by remember(result) { mutableFloatStateOf(1f) }
    var picture by remember(result) { mutableStateOf<ImageBitmap?>(null) }
    val background = MaterialTheme.colorScheme.surfaceVariant
    LaunchedEffect(result, background) {
        // The flow keeps only the newest angle, so a drag never waits for or cancels a frame.
        snapshotFlow { Triple(yaw, elevation, zoom) }.collect { (turn, tilt, scale) ->
            picture = withContext(Dispatchers.Default) {
                val size = 480
                val pixels = PointCloudRaster.render(result, size, turn.toDouble(), tilt.toDouble(), scale.toDouble(), background.toArgb())
                Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        }
    }
    val area = Modifier.fillMaxWidth().aspectRatio(1.15f).clip(cardShape).background(background)
        .pointerInput(result) {
            detectTransformGestures { _, pan, scale, rotation ->
                yaw -= pan.x * .008f + Math.toRadians(rotation.toDouble()).toFloat()
                elevation = (elevation + pan.y * .006f).coerceIn(-.2f, 1.5f)
                zoom = (zoom * scale).coerceIn(.6f, 4f)
            }
        }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val shown = picture
        if (shown == null) Column(area) {} else Image(shown, "Pontos 3D do objeto. Arraste para girar.", area)
        Text("Arraste para girar e use dois dedos para aproximar.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
