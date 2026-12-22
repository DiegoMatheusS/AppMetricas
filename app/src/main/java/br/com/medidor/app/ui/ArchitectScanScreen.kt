package br.com.medidor.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.domain.Architect3dGeometry
import java.io.File

/**
 * Capture a physical paper floor plan using the live camera preview.
 * A captured image is stored as a 2D reference and must still be reviewed,
 * calibrated and traced; no walls/scale are inferred from pixels.
 */
@Composable
fun ArchitectScanScreen(
    onBack: () -> Unit,
    onCaptured: () -> Unit,
    onReview: () -> Unit = {},
    onEdit: () -> Unit = {}
) {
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
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmOverwrite by remember { mutableStateOf(false) }
    var scanMode by rememberSaveable { mutableStateOf("capture") }
    var paperWidthText by rememberSaveable { mutableStateOf("21") }
    var appliedPaperWidth by rememberSaveable { mutableStateOf(21f) }
    var arStatus by remember { mutableStateOf("Aponte para a folha impressa.") }
    var scanInfo by remember { mutableStateOf<String?>(null) }
    val storage = remember(context) { ArchitectPlanStore(context.applicationContext) }
    var plan by remember { mutableStateOf(storage.load()) }
    val floor = plan.floors.getOrNull(plan.selectedFloor)
    val arReady = floor?.calibrated == true && floor.imageFile != null &&
        Architect3dGeometry.model(plan, allFloors = true).isNotEmpty()
    val arMode = scanMode == "ar" && arReady
    val view = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(granted, owner, view, arMode) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        if (granted && owner != null && !arMode) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (!disposed) try {
                    val service = future.get()
                    val livePreview = Preview.Builder().build().apply {
                        setSurfaceProvider(view.surfaceProvider)
                    }
                    val cameraCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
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

    fun scanPlan(overwrite: Boolean = false) {
        val existing = ArchitectPlanStore(context.applicationContext).load()
        val currentFloor = existing.floors[existing.selectedFloor]
        if (!overwrite &&
            (currentFloor.imageFile != null ||
                currentFloor.walls.isNotEmpty() ||
                currentFloor.openings.isNotEmpty())
        ) {
            confirmOverwrite = true
            return
        }
        val camera = capture ?: return
        busy = true
        error = null
        scanInfo = null
        val file = File(context.cacheDir,
            "planta_${SystemClock.elapsedRealtimeNanos()}.jpg")
        camera.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(
                    outputFileResults: ImageCapture.OutputFileResults
                ) {
                    var bitmap: Bitmap? = null
                    try {
                        bitmap = SampledPhotos.fromFile(file)
                        val storage = ArchitectPlanStore(context.applicationContext)
                        val current = storage.load()
                        val floorIndex = current.selectedFloor
                        val floor = current.floors[floorIndex]
                        val name = storage.saveImage(bitmap)
                        val floors = current.floors.toMutableList()
                        floors[floorIndex] = floor.copy(
                            imageFile = name,
                            imageWidth = bitmap.width,
                            imageHeight = bitmap.height,
                            referenceStart = null,
                            referenceEnd = null,
                            walls = emptyList(),
                            openings = emptyList(),
                            alignmentPoint = null,
                            secondAlignmentPoint = null
                        )
                        storage.save(current.copy(floors = floors))
                        plan = storage.load()
                        scanInfo = "Planta salva. Revise a escala e as paredes para " +
                            "sobrepor a maquete no papel."
                        onCaptured()
                    } catch (e: Exception) {
                        error = "Falha ao salvar planta: ${e.localizedMessage}"
                    } finally {
                        bitmap?.recycle()
                        file.delete()
                        busy = false
                    }
                }
                override fun onError(
                    exception: androidx.camera.core.ImageCaptureException
                ) {
                    error = exception.localizedMessage ?: "Falha ao capturar planta."
                    file.delete()
                    busy = false
                }
            }
        )
    }

    fun applyPaperWidth() {
        val newWidth = paperWidthText.replace(',', '.').toFloatOrNull()
        if (newWidth != null && newWidth.isFinite() && newWidth > 0f && newWidth <= 200f) {
            appliedPaperWidth = newWidth
            error = null
        } else {
            error = "Informe a largura impressa entre 0 e 200 cm."
        }
    }

    if (confirmOverwrite) {
        AlertDialog(
            onDismissRequest = { confirmOverwrite = false },
            title = { Text("Substituir planta existente?") },
            text = {
                Text("O pavimento atual já contém uma imagem ou paredes. A nova " +
                    "captura apagará as marcações e escala existentes.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmOverwrite = false
                    scanPlan(overwrite = true)
                }) { Text("Escanear e substituir") }
            },
            dismissButton = {
                TextButton(onClick = { confirmOverwrite = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    val limeButton = ButtonDefaults.buttonColors(
        containerColor = lime, contentColor = ink,
        disabledContainerColor = Color(0xFF26392E),
        disabledContentColor = Color.White.copy(alpha = .45f)
    )
    val canScan = granted && capture != null && !busy
    BoxWithConstraints(Modifier.fillMaxSize().background(ink).imePadding()) {
        val dockLimit = maxHeight * .6f
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxWidth().weight(1f).clipToBounds()
                    .semantics { contentDescription = "Visor da planta" },
                contentAlignment = Alignment.Center
            ) {
                if (!granted) {
                    Button(onClick = { request.launch(Manifest.permission.CAMERA) },
                        colors = limeButton) { Text("Permitir câmera") }
                } else if (arMode) {
                    ArchitectPaperArPreview(
                        printedWidthCm = appliedPaperWidth,
                        onStatus = { arStatus = it }
                    )
                } else {
                    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().clipToBounds())
                    PaperFrame(lime)
                }
            }
            MeasurementDock(
                title = if (arMode) "Maquete no papel" else "Escanear planta",
                message = error ?: if (arMode) arStatus
                    else scanInfo ?: "Enquadre toda a folha dentro das marcas.",
                modifier = Modifier.heightIn(max = dockLimit).verticalScroll(rememberScrollState()),
                collapsedAction = if (arMode) null else {
                    {
                        Button(
                            enabled = canScan, onClick = { scanPlan() },
                            modifier = Modifier.height(40.dp), colors = limeButton
                        ) { Text(if (busy) "Salvando..." else "Escanear", fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold) }
                    }
                }
            ) {
                if (arMode) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = paperWidthText,
                            onValueChange = { paperWidthText = it },
                            label = { Text("Largura da folha (cm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedLabelColor = lime,
                                unfocusedLabelColor = Color.White.copy(alpha = .75f),
                                focusedBorderColor = lime,
                                unfocusedBorderColor = Color.White.copy(alpha = .5f),
                                cursorColor = lime
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        Button(onClick = ::applyPaperWidth, colors = limeButton) { Text("Aplicar") }
                    }
                } else {
                    Button(
                        enabled = canScan, onClick = { scanPlan() },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(12.dp), colors = limeButton
                    ) { Text(if (busy) "Salvando planta..." else "Escanear planta",
                        fontWeight = FontWeight.SemiBold) }
                }
                MeasurementToolRow(listOf(
                    MeasureAction("Voltar", icon = MeasureIcon.BACK, action = onBack),
                    MeasureAction("Câmera", "Câmera para escanear a planta", MeasureIcon.PHOTO,
                        selected = !arMode) {
                        scanMode = "capture"
                        error = null
                    },
                    MeasureAction("AR no papel", "Sobrepor a maquete no papel em AR",
                        MeasureIcon.MODEL, selected = arMode, enabled = !busy) {
                        if (arReady) {
                            scanMode = "ar"
                            error = null
                        } else {
                            error = "Para usar AR no papel, escaneie uma planta, " +
                                "calibre a escala e desenhe as paredes no editor."
                        }
                    },
                    MeasureAction("Revisar", "Revisar planta em 2D e 3D", MeasureIcon.PLAN,
                        enabled = !busy, action = onReview),
                    MeasureAction("Editor", "Abrir editor de plantas", MeasureIcon.EDIT,
                        enabled = !busy, action = onEdit)
                ), columns = 5)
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
