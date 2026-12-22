package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.medidor.app.data.ObjectScanStore
import br.com.medidor.app.data.SavedObjectScan
import br.com.medidor.app.domain.ObjectScanCoverage
import br.com.medidor.app.domain.ObjectScanResult
import br.com.medidor.app.domain.PlyExporter
import br.com.medidor.app.domain.PointCloudRaster
import br.com.medidor.app.domain.ScanText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saved objects, the button that starts a new scan, and the detail of the selected object. */
@Composable
internal fun ObjectScanScreen(openId: String?, onOpen: (String?) -> Unit, onUsePhotos: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ObjectScanStore(context.applicationContext) }
    var scans by remember { mutableStateOf(emptyList<SavedObjectScan>()) }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(revision) {
        scans = withContext(Dispatchers.IO) { store.list() }
        if (openId != null && scans.none { it.id == openId }) onOpen(null)
    }
    val launcher = rememberScanLauncher { id -> onOpen(id); revision++ }
    val open = scans.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { onOpen(null) }
        ObjectScanDetail(open, store, onChanged = { revision++ }, onClose = { onOpen(null) })
        return
    }
    ScanList(
        title = "Medir um objeto em 3D",
        description = "Aponte para o objeto e dê a volta nele. O app mostra comprimento, largura e altura ao vivo.",
        action = "Escanear objeto",
        limitMessage = "Limite de ${ObjectScanStore.MAX_SCANS} objetos atingido. Exclua um para continuar."
            .takeIf { scans.size >= ObjectScanStore.MAX_SCANS },
        problem = launcher.problem,
        alternative = "Usar o modo Por fotos",
        onAlternative = onUsePhotos,
        tips = listOf("Objetos entre 30 cm e 2 m, apoiados no chão ou na mesa.",
            "Deixe um espaço livre em volta, longe da parede.",
            "Use boa luz. Vidro, espelho e metal brilhante falham."),
        savedTitle = "Objetos salvos",
        items = scans.map { ScanListItem(it.id, it.info.name, ScanText.summary(it.info.box)) },
        onStart = { launcher.start(ObjectScanActivity.intent(context)) },
        onOpen = onOpen
    )
}

@Composable
private fun ObjectScanDetail(scan: SavedObjectScan, store: ObjectScanStore, onChanged: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember(scan.id) { mutableStateOf<ObjectScanResult?>(null) }
    var unreadable by remember(scan.id) { mutableStateOf(false) }
    var feedback by remember(scan.id) { mutableStateOf<String?>(null) }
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
    ScanDetail(
        name = scan.info.name, createdAt = scan.info.createdAt, kind = "objeto", feedback = feedback,
        onRename = { store.rename(scan.id, it) }, onDelete = { store.delete(scan.id) },
        onChanged = onChanged, onClose = onClose,
        primaryLabel = "Exportar 3D",
        onPrimary = { feedback = null; export.launch("objeto-3d.ply") }.takeIf { result != null }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ScanMeasure("Comprimento", ScanText.length(scan.info.box.length), Modifier.weight(1f))
            ScanMeasure("Largura", ScanText.length(scan.info.box.width), Modifier.weight(1f))
            ScanMeasure("Altura", ScanText.length(scan.info.box.height), Modifier.weight(1f))
        }
        result?.let { PointCloudPreview(it) }
        if (unreadable) Text("Não foi possível abrir os pontos 3D deste objeto. As medidas acima continuam válidas.")
        ScanNote(buildString {
            append("Medida estimada. ${scan.info.sidesSeen} de ${ObjectScanCoverage.SIDES} lados filmados")
            append(if (scan.info.seenFromAbove) ", com a parte de cima." else ", sem a parte de cima.")
            if (scan.info.sidesSeen < ObjectScanCoverage.SIDES) append(" Uma volta completa melhora o resultado.")
        })
    }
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
    val area = Modifier.fillMaxWidth().aspectRatio(1.15f).clip(ScanCardShape).background(background)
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
