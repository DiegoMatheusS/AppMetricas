package br.com.medidor.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.Size
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import br.com.medidor.app.domain.CameraPreviewGeometry
import br.com.medidor.app.domain.Piece
import br.com.medidor.app.domain.PlanPixel
import kotlin.math.max
import kotlinx.coroutines.delay

private val Ink = Color(0xFF14251F)
private val Lime = Color(0xFFC0F565)
private val Sensitivities = listOf(30 to "Sensível", 45 to "Normal", 65 to "Restrito")

/**
 * Counts loose pieces with the moving camera, on the phone. Each piece that counts gets its outline
 * and a number; touching one counts only the ones like it.
 */
@Composable
fun LiveObjectCountScreen(onSave: (String, String) -> Unit = { _, _ -> }, onPhoto: (Bitmap, List<Offset>) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (granted) PieceCounter(onSave, onPhoto) else Column(
        Modifier.fillMaxSize().background(Ink).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Contagem de peças", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text("A câmera acha as peças no próprio aparelho. Toque em uma delas para contar só as iguais.", color = Color.White)
        Button(onClick = { permission.launch(Manifest.permission.CAMERA) }, colors = limeButton()) { Text("Permitir câmera") }
    }
}

@Composable
private fun PieceCounter(onSave: (String, String) -> Unit, onPhoto: (Bitmap, List<Offset>) -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var frame by remember { mutableStateOf<PieceCountFrame?>(null) }
    var sensitivity by remember { mutableStateOf(45) }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(saved) {
        // Counting continues after saving; free the button for the next reading.
        if (saved) { delay(2500); saved = false }
    }
    LaunchedEffect(notice) {
        if (notice != null) { delay(6000); notice = null }
    }
    val preview = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // The faster mode draws outside of its place and covers the title and the buttons.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analyzer = remember(context) {
        val main = ContextCompat.getMainExecutor(context)
        PieceCountAnalyzer(context.applicationContext) { result ->
            main.execute {
                frame = result.getOrNull()
                error = if (result.isSuccess) null else "Não foi possível ler a imagem da câmera. Use Por foto para contar."
            }
        }
    }
    PieceCamera(preview, analyzer, onStopped = { frame = null }, onError = { error = it })

    Column(Modifier.fillMaxSize().background(Ink)) {
        CounterHeader(onRestart = {
            notice = null
            saved = false
            analyzer.restart(sensitivity)
        })
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().background(Color.Black)) {
            AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
            CountedPieces(frame) { shown, point ->
                saved = false
                analyzer.choose(shown, point) { choice ->
                    ContextCompat.getMainExecutor(context).execute {
                        notice = when (choice) {
                            PieceChoice.FOUND -> null
                            PieceChoice.LOOKING -> "Olhando essa peça mais de perto…"
                            PieceChoice.NOT_FOUND -> "Não achei uma peça inteira nesse ponto. Aproxime a câmera ou melhore a luz."
                        }
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val shown = frame
            CountRow(shown, saved) { count ->
                onSave("Contagem de peças", "$count ${kind(count, shown?.filtering == true)} (estimativa visual pela câmera)")
                saved = true
            }
            Text(error ?: notice ?: when {
                saved -> "Contagem salva no histórico deste aparelho."
                shown?.confirmed == 0 -> "Separe as peças, aproxime a câmera e use um fundo de outra cor."
                shown?.filtering == true -> "Contando só as peças iguais à que você tocou."
                else -> "Toque em uma peça para contar só as iguais."
            }, color = if (error != null) Color(0xFFFFB0A0) else Color.White, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Sensitivities.forEach { (choice, name) ->
                    PanelButton(name, Modifier.weight(1f), chosen = sensitivity == choice) {
                        sensitivity = choice
                        notice = null
                        saved = false
                        analyzer.restart(choice)
                    }
                }
                PanelButton("Conferir foto", Modifier.weight(1.35f), enabled = shown != null) { shown?.let { onPhoto(it.photo(), it.marks()) } }
            }
            Text("Peças encostadas ou cortadas pela borda podem faltar.", color = Color.White.copy(alpha = .7f), fontSize = 11.sp)
        }
    }
}

/** Keeps the camera on while the screen is open, sending the same part of the picture to both. */
@Composable
private fun PieceCamera(preview: PreviewView, analyzer: PieceCountAnalyzer, onStopped: () -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val owner = context as? ComponentActivity
    val stopped by rememberUpdatedState(onStopped)
    val failed by rememberUpdatedState(onError)
    DisposableEffect(owner, preview, analyzer) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        var bound = false
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stopped() }
        fun bind() {
            val camera = provider ?: return
            // Known only after the screen is laid out.
            val viewport = preview.viewPort ?: return
            if (disposed || bound || owner == null) return
            try {
                val shown = Preview.Builder().build().apply { setSurfaceProvider(preview.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analyzer.executor, analyzer)
                camera.unbindAll()
                camera.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA,
                    UseCaseGroup.Builder().addUseCase(shown).addUseCase(analysis).setViewPort(viewport).build())
                bound = true
            } catch (failure: Exception) {
                failed(failure.localizedMessage ?: "Não foi possível iniciar a câmera.")
            }
        }
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bind() }
        preview.addOnLayoutChangeListener(listener)
        if (owner == null) failed("Câmera indisponível nesta tela.") else {
            owner.lifecycle.addObserver(observer)
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (!disposed) try {
                    provider = future.get()
                    bind()
                } catch (failure: Exception) {
                    failed(failure.localizedMessage ?: "Não foi possível abrir a câmera.")
                }
            }, ContextCompat.getMainExecutor(context))
        }
        onDispose {
            disposed = true
            owner?.lifecycle?.removeObserver(observer)
            preview.removeOnLayoutChangeListener(listener)
            provider?.unbindAll()
            analyzer.close()
        }
    }
}

@Composable
private fun CounterHeader(onRestart: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween
) {
    Text("Contador de peças", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    TextButton(onClick = onRestart) { Text("Nova leitura", color = Lime) }
}

/** Outline and number of each piece that counts. [onTouch] gets the picture on the screen and the point in it. */
@Composable
private fun CountedPieces(frame: PieceCountFrame?, onTouch: (PieceCountFrame, PlanPixel) -> Unit) {
    // Avoid cancelling a finger gesture on every incoming camera frame.
    val latest by rememberUpdatedState(frame)
    val touched by rememberUpdatedState(onTouch)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = "Câmera do contador" }.pointerInput(Unit) {
            detectTapGestures { position ->
                val shown = latest ?: return@detectTapGestures
                if (size.width <= 0 || size.height <= 0) return@detectTapGestures
                CameraPreviewGeometry(shown.width, shown.height, size.width.toFloat(), size.height.toFloat())
                    .imagePoint(position.x, position.y)?.let { (x, y) -> touched(shown, PlanPixel(x.toDouble(), y.toDouble())) }
            }
        }
    ) {
        if (frame == null) return@Canvas
        val geometry = CameraPreviewGeometry(frame.width, frame.height, size.width, size.height)
        frame.pieces.forEachIndexed { index, piece -> drawPiece(piece, index + 1, geometry, measurer) }
    }
}

private fun DrawScope.drawPiece(piece: Piece, number: Int, geometry: CameraPreviewGeometry, measurer: TextMeasurer) {
    val corners = piece.outline.map { geometry.viewPoint(it.x.toFloat(), it.y.toFloat()) }
    val outline = Path().apply {
        corners.forEachIndexed { index, (x, y) -> if (index == 0) moveTo(x, y) else lineTo(x, y) }
        close()
    }
    drawPath(outline, Ink.copy(alpha = .6f), style = Stroke(5.dp.toPx(), join = StrokeJoin.Round))
    drawPath(outline, Lime, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round))
    val label = measurer.measure("$number", TextStyle(color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold))
    val radius = max(label.size.width, label.size.height) / 2f + 2.dp.toPx()
    val (x, middle) = geometry.viewPoint(piece.center.x.toFloat(), piece.center.y.toFloat())
    val top = corners.minOf { it.second }
    // A number would hide a small piece, so it goes above it.
    val y = if (middle - top > radius * 1.5f) middle else top - radius - 3.dp.toPx()
    drawCircle(Lime, radius, Offset(x, y))
    drawText(label, topLeft = Offset(x - label.size.width / 2f, y - label.size.height / 2f))
}

@Composable
private fun CountRow(frame: PieceCountFrame?, saved: Boolean, onSave: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween
) {
    val confirmed = frame?.confirmed
    val count = confirmed ?: frame?.pieces?.size
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (count != null) Text("$count", color = Lime, fontSize = 38.sp, fontWeight = FontWeight.SemiBold)
        Column {
            Text(if (count == null) "Iniciando a câmera…" else kind(count, frame?.filtering == true), color = Color.White, fontSize = 15.sp)
            if (count != null && confirmed == null) Text("conferindo…", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
        }
    }
    Button(
        enabled = confirmed != null && confirmed > 0 && !saved,
        onClick = { confirmed?.let(onSave) },
        colors = limeButton(), shape = RoundedCornerShape(12.dp)
    ) { Text(if (saved) "Salvo" else "Salvar") }
}

@Composable
private fun PanelButton(name: String, modifier: Modifier, chosen: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) = OutlinedButton(
    onClick = onClick, modifier = modifier, enabled = enabled && !chosen,
    contentPadding = PaddingValues(horizontal = 4.dp), shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.outlinedButtonColors(contentColor = Lime,
        disabledContainerColor = if (chosen) Lime else Color.Transparent, disabledContentColor = if (chosen) Ink else Lime.copy(alpha = .4f))
) { Text(name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable
private fun limeButton() = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink)

private fun kind(count: Int, filtering: Boolean) = when {
    filtering && count == 1 -> "peça igual à escolhida"
    filtering -> "peças iguais"
    count == 1 -> "peça encontrada"
    else -> "peças encontradas"
}

private fun PieceCountFrame.photo() = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

private fun PieceCountFrame.marks() = pieces.map { Offset((it.center.x / width).toFloat(), (it.center.y / height).toFloat()) }
