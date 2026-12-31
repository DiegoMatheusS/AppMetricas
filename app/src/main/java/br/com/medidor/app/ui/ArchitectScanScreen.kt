package br.com.medidor.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.data.ArchitectProjectManager
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.PlanModel
import br.com.medidor.app.domain.PlanSheetGeometry
import br.com.medidor.app.domain.SheetFormat
import br.com.medidor.app.vision.PlanSheetDetector
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the plan that is about to arrive becomes. Only [OPEN_FLOOR] takes the place of another plan. */
enum class ScanTarget { NEW_PROJECT, OPEN_FLOOR, NEW_FLOOR }

/**
 * Brings a printed plan from the camera, or a picture of one from the gallery. The sheet is cropped
 * here and [onCaptured] goes on with the walls and the model.
 */
@Composable
fun ArchitectScanScreen(onBack: () -> Unit, onCaptured: () -> Unit, onEdit: () -> Unit = {},
                        target: ScanTarget = ScanTarget.NEW_PROJECT) {
    val context = LocalContext.current
    val owner = context as? ComponentActivity
    val ink = Color(0xFF14251F)
    val lime = Color(0xFFC0F565)
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val request = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted = it }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    val storage = remember(context) { ArchitectPlanStore(context.applicationContext) }
    /** The open project, which a new one leaves as it is. */
    val saved = remember { storage.load() }
    val newProject = target == ScanTarget.NEW_PROJECT
    val plan = if (newProject) remember { ArchitectPlan() } else saved
    /** The floor that the plan is for. One past the last is the floor that it will add to the building. */
    var level by remember { mutableStateOf(if (target == ScanTarget.NEW_FLOOR) plan.floors.size else plan.selectedFloor) }
    val adding = level > plan.floors.lastIndex
    val floor = plan.floors.getOrNull(level) ?: plan.nextFloor()
    var error by remember {
        mutableStateOf(if (newProject || storage.isIntact()) null
            else "Parte do projeto salvo não pôde ser lida. Veja como proceder no Editor.")
    }
    var busy by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<PlanSheetDraft?>(null) }
    /** The new plan waits for the person to accept losing the current one. */
    var replacing by remember { mutableStateOf(false) }
    var sheetFormat by rememberSaveable { mutableStateOf(SheetFormat.A4) }
    var printedScale by rememberSaveable { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    // The model needs the camera for itself, so this screen gives it back before opening the other one.
    var inAr by remember { mutableStateOf(false) }
    val arLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { inAr = false }
    LaunchedEffect(inAr) { if (inAr) arLauncher.launch(ArchitectArActivity.intent(context, onPaper = true)) }
    val view = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val reviewing = draft != null
    DisposableEffect(granted, owner, view, inAr, reviewing) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        if (granted && owner != null && !inAr && !reviewing) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (!disposed) try {
                    val service = future.get()
                    val livePreview = Preview.Builder().build().apply {
                        setSurfaceProvider(view.surfaceProvider)
                    }
                    val cameraCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .build()
                    service.unbindAll()
                    service.bindToLifecycle(
                        owner, CameraSelector.DEFAULT_BACK_CAMERA,
                        livePreview, cameraCapture
                    )
                    provider = service
                    capture = cameraCapture
                } catch (e: Exception) {
                    error = e.localizedMessage ?: "Falha ao iniciar a câmera."
                }
            }, ContextCompat.getMainExecutor(context))
        }
        onDispose {
            disposed = true
            provider?.unbindAll()
            capture = null
        }
    }

    /** Every photo goes through the same check, wherever it came from. */
    fun review(failure: String, load: () -> Bitmap) {
        busy = true
        error = null
        scope.launch {
            try {
                draft = withContext(Dispatchers.Default) {
                    val photo = load()
                    // A picture without the outline of a sheet, such as a file sent by the architect, is used whole.
                    val found = runCatching { PlanSheetDetector.detect(photo) }.getOrNull()
                    PlanSheetDraft(photo, found ?: PlanSheetGeometry.defaultCorners, found != null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "$failure: ${e.localizedMessage}"
            } finally {
                busy = false
            }
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) review("Falha ao abrir a imagem") { SampledPhotos.fromUri(context.contentResolver, uri) }
    }
    fun openGallery() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    fun takePhoto() {
        val camera = capture ?: return
        busy = true
        error = null
        val file = File(context.cacheDir, "planta_${SystemClock.elapsedRealtimeNanos()}.jpg")
        camera.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) =
                    review("Falha ao abrir a foto") {
                        try { SampledPhotos.fromFile(file) } finally { file.delete() }
                    }

                override fun onError(exception: ImageCaptureException) {
                    error = exception.localizedMessage ?: "Falha ao capturar planta."
                    file.delete()
                    busy = false
                }
            }
        )
    }
    fun askForCamera() = request.launch(Manifest.permission.CAMERA)
    fun scan() = if (granted) takePhoto() else askForCamera()

    fun saveDraft() {
        val scanned = draft ?: return
        if (busy) return
        busy = true
        error = null
        val scale = printedScale
        val format = sheetFormat
        scope.launch {
            try {
                withContext(Dispatchers.Default) {
                    val photo = scanned.photo
                    val corners = PlanSheetGeometry.order(scanned.corners, photo.width, photo.height)
                    val sheet = if (scanned.cropping) PlanSheetGeometry.orientedSize(format, corners, photo.width, photo.height)
                        else null
                    val image = if (sheet == null) photo
                        else PlanBitmapRectifier.rectify(photo, corners, sheet.widthCm, sheet.heightCm)
                    try {
                        val name = storage.saveImage(image)
                        val next = PlanSheetGeometry.replaceImage(floor, name, image.width, image.height, sheet, scale)
                        val changed = plan.copy(floors = plan.floors.take(level) + next + plan.floors.drop(level + 1), selectedFloor = level)
                        if (newProject) ArchitectProjectManager(context.applicationContext).start(changed) else storage.save(changed)
                    } finally { if (image !== photo) image.recycle() }
                }
                onCaptured()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Falha ao salvar planta: ${e.localizedMessage}"
            } finally {
                busy = false
            }
        }
    }

    /** What was marked on the current plan is only lost here, so this is the moment to ask. */
    fun useDraft() {
        if (floor.hasMarks) replacing = true else saveDraft()
    }

    fun discardDraft() {
        if (busy) return
        draft = null
        error = null
    }
    BackHandler(enabled = reviewing) { discardDraft() }

    if (replacing) ReplacePlanDialog(floor, onConfirm = { replacing = false; saveDraft() }, onDismiss = { replacing = false })

    val limeButton = ButtonDefaults.buttonColors(
        containerColor = lime, contentColor = ink,
        disabledContainerColor = Color(0xFF26392E),
        disabledContentColor = Color.White.copy(alpha = .45f)
    )
    // Without the permission the same button asks for it.
    val canScan = !busy && (!granted || capture != null)
    BoxWithConstraints(Modifier.fillMaxSize().background(ink).imePadding()) {
        val dockLimit = maxHeight * .6f
        Column(Modifier.fillMaxSize()) {
            // The first plan needs no choice of floor.
            if (adding || plan.floors.any { it.walls.isNotEmpty() }) EditorBar(plan, level, { level = it },
                { if (plan.floors.last().walls.isEmpty()) error = "Primeiro analise a planta do ${plan.floors.last().title}." else level = plan.floors.size },
                enabled = !busy)
            Box(
                Modifier.fillMaxWidth().weight(1f).clipToBounds()
                    .semantics { contentDescription = "Visor da planta" },
                contentAlignment = Alignment.Center
            ) {
                val scanned = draft
                if (scanned != null) {
                    PlanSheetCorners(scanned) { index, dx, dy ->
                        // Read the latest draft: several drags can arrive before the next frame.
                        if (!busy) draft = draft?.let {
                            it.copy(corners = PlanSheetGeometry.moveCorner(it.corners, index, dx, dy))
                        }
                    }
                } else if (!granted) {
                    Button(onClick = { askForCamera() }, colors = limeButton) { Text("Permitir câmera") }
                } else {
                    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().clipToBounds())
                    PaperFrame(lime)
                }
            }
            MeasurementDock(
                title = if (reviewing) "Confira a planta" else if (plan.floors.size > 1 || adding) "Planta do ${floor.title}" else "Planta em 3D",
                message = error ?: draft?.let {
                    if (it.cropping) "Deixe os cantos sobre os da folha e toque em Analisar."
                    else "Toque em Analisar: o app encontra paredes, portas e janelas e monta o 3D."
                } ?: if (adding) "Traga a planta deste andar. Ele sobe direto para cima do andar de baixo."
                    else "Escaneie a folha ou abra uma foto da galeria. O app monta o 3D sozinho. Use plantas em preto e branco.",
                modifier = Modifier.heightIn(max = dockLimit).verticalScroll(rememberScrollState()),
                collapsedAction = {
                    MeasurementQuickActions(if (reviewing) listOf(
                        MeasureAction("Outra", "Escolher outra foto", MeasureIcon.RESET, enabled = !busy) { discardDraft() },
                        MeasureAction(if (busy) "Abrindo" else "Analisar", "Analisar planta", MeasureIcon.MODEL,
                            selected = !busy, enabled = !busy) { useDraft() }
                    ) else listOf(
                        MeasureAction("Galeria", "Abrir da galeria", MeasureIcon.GALLERY, enabled = !busy) { openGallery() },
                        MeasureAction(if (busy) "Abrindo" else "Escanear", "Escanear planta", MeasureIcon.PHOTO,
                            selected = canScan, enabled = canScan) { scan() }
                    ))
                }
            ) {
                if (reviewing) {
                    PlanSheetActions(
                        cropping = draft?.cropping == true,
                        onCropping = { cropping -> draft = draft?.copy(cropping = cropping) },
                        format = sheetFormat, onFormat = { sheetFormat = it },
                        printedScale = printedScale, onScale = { printedScale = it },
                        busy = busy, colors = limeButton,
                        onAnalyze = { useDraft() },
                        onRetake = { discardDraft() }
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val large = Modifier.weight(1f).height(50.dp)
                        Button(enabled = canScan, onClick = { scan() }, modifier = large,
                            shape = RoundedCornerShape(12.dp), colors = limeButton) {
                            Text(if (busy) "Abrindo…" else "Escanear planta", fontWeight = FontWeight.SemiBold)
                        }
                        Button(enabled = !busy, onClick = { openGallery() }, modifier = large,
                            shape = RoundedCornerShape(12.dp), colors = limeButton) {
                            Text("Abrir da galeria", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    MeasurementToolRow(listOf(
                        MeasureAction("Voltar", icon = MeasureIcon.BACK, action = onBack),
                        MeasureAction("AR no papel", "Sobrepor a maquete no papel em AR",
                            MeasureIcon.MODEL, enabled = !busy) {
                            if (PlanModel.hasSheet(saved)) {
                                inAr = true
                                error = null
                            } else {
                                error = "Para usar AR no papel, primeiro escaneie a planta e termine a maquete dela."
                            }
                        },
                        MeasureAction("Editor", "Abrir editor de plantas", MeasureIcon.EDIT,
                            enabled = !busy, action = onEdit)
                    ), columns = 3)
                }
            }
        }
    }
}

/** Corner marks that help to fit the whole sheet in the viewfinder. */
@Composable
private fun PaperFrame(color: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val margin = 20.dp.toPx()
        val span = 29.dp.toPx()
        val stroke = 3.dp.toPx()
        val right = size.width - margin
        val bottom = size.height - margin
        listOf(
            Offset(margin, margin), Offset(right, margin),
            Offset(margin, bottom), Offset(right, bottom)
        ).forEachIndexed { index, point ->
            val horizontal = if (index % 2 == 0) span else -span
            val vertical = if (index < 2) span else -span
            drawLine(color, point, Offset(point.x + horizontal, point.y), stroke)
            drawLine(color, point, Offset(point.x, point.y + vertical), stroke)
        }
    }
}
