package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import br.com.medidor.app.data.MeasurementPreferences
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.medidor.app.domain.*
import java.text.NumberFormat
import java.util.Locale

/** A frozen photograph keeps taps aligned even on devices without ARCore. */
@Composable
internal fun PointPhotoMeasurementScreen(
    photo: Bitmap,
    initialArea: Boolean,
    onBack: () -> Unit,
    onSave: (String, String) -> Unit,
    initialObjectSeed: NormalizedPoint? = null,
    onAutomatic: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val preferences = remember(context) { MeasurementPreferences(context.applicationContext) }
    var pointSize by remember { mutableStateOf(preferences.pointSize) }
    var pointOptions by remember { mutableStateOf(false) }
    var farHelp by remember { mutableStateOf(false) }
    var referencePicking by remember(photo) { mutableStateOf(false) }
    var resetKey by remember(photo) { mutableStateOf(0) }
    var automaticArea by remember(photo) { mutableStateOf<ObjectOutline?>(null) }
    /** Null while the reference is a line of known length. */
    var sheet by remember(photo) { mutableStateOf<ReferenceSheet?>(null) }
    var sheetReady by remember(photo) { mutableStateOf(false) }
    var sheetTurned by remember(photo) { mutableStateOf(false) }
    var areaMode by remember(photo) { mutableStateOf(initialArea) }
    val reference = remember(photo) { mutableStateListOf<NormalizedPoint>() }
    val points = remember(photo) { mutableStateListOf<NormalizedPoint>() }
    var scaleMm by remember(photo) { mutableStateOf<Double?>(null) }
    var scaleDialog by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf("10") }
    var unit by remember { mutableStateOf(LengthUnit.CENTIMETERS) }
    var saved by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val number = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("pt-BR")).apply { maximumFractionDigits = 2 } }
    fun length(mm: Double) = if (mm >= 1000) "${number.format(mm / 1000)} m" else "${number.format(mm / 10)} cm"
    val span = if (reference.size == 2) PhotoCalibration.distancePixels(reference[0], reference[1], photo.width, photo.height) else null
    val scale = sheet.let { chosen ->
        if (chosen != null) (if (sheetReady) PhotoScale.sheet(reference.toList(), chosen, photo.width, photo.height, sheetTurned) else null)
        else if (scaleMm != null && reference.size == 2) PhotoScale.line(reference[0], reference[1], scaleMm!!, photo.width, photo.height)
        else null
    }
    val calibrated = if (sheet != null) sheetReady else scaleMm != null
    val distance = if (areaMode) null else scale?.path(points.toList())
    val validOutline = if (!areaMode) null else automaticArea?.trace
        ?: points.toList().takeIf { PointMeasurementGeometry.polygonAreaPixels2(it, photo.width, photo.height) != null }
    val area = validOutline?.let { scale?.area(it) }
    // A single line cannot tell whether the photograph is inclined, so only a sheet has a margin.
    val margin = sheet?.takeIf { sheetReady && (distance != null || area != null) }?.let { chosen ->
        val marks = if (area != null) automaticArea?.corners ?: points.toList() else points.toList()
        PhotoScale.sheetMargin(reference.toList(), chosen, photo.width, photo.height, sheetTurned, marks) { used, moved ->
            if (areaMode) used.area(moved) else used.path(moved)
        }
    }
    fun surface(mm2: Double, shownWith: Double = mm2) =
        if (shownWith >= 1_000_000) "${number.format(mm2 / 1_000_000)} m²" else "${number.format(mm2 / 100)} cm²"
    val result = distance?.let { (if (points.size > 2) "Total: " else "Distância: ") + length(it) } ?: area?.let { "Área: ${surface(it)}" }
    val resultWithMargin = result?.let { text ->
        text + margin?.let { " ± " + if (area != null) surface(it, shownWith = area) else length(it) }.orEmpty()
    }
    val instruction = when {
        !calibrated && !referencePicking -> "Foto: toque inativo. Ative Escala ou Objeto; Auto mede no ambiente sem referência."
        !calibrated && sheet != null -> "Toque nos quatro cantos: ${sheet!!.label} (${reference.size}/4). A folha precisa estar no mesmo plano do objeto."
        !calibrated && reference.size < 2 -> "Foto: marque uma referência conhecida. Para calcular sem digitar tamanho, use Auto."
        !calibrated -> "2. Informe quanto mede a linha amarela para definir a escala."
        scale == null -> if (sheet != null) "Os cantos não formam a referência. Arraste os pontos amarelos até os cantos."
            else "Afaste os pontos da referência para calcular a medida."
        points.isEmpty() -> "3. Toque no objeto para selecionar suas arestas ou use Pontos."
        areaMode && points.size < 3 -> "3. Toque em pelo menos três cantos, na ordem, para calcular a área."
        areaMode && area == null -> "O contorno ainda não fecha. Continue marcando os cantos, na ordem, ou desfaça o último."
        !areaMode && points.size < 2 -> "3. Toque no início e no fim da distância. Mais pontos somam os trechos."
        sheet == null -> "Medida fixada, válida para foto tirada de frente. Se estiver inclinada, use Folha A4 ou Cartão em Escala."
        else -> "Medida fixada. Arraste as pontas para ajustar ou salve."
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        InteractiveMeasurementPhoto(
            photo,reference,points,calibrated,areaMode,pointSize,
            title = resultWithMargin ?: if (areaMode) "Foto · Área" else "Foto · Régua",
            message = notice ?: instruction,
            referencePicking = referencePicking,
            resetKey = resetKey,
            onReferenceModeChange = { referencePicking = it; notice = null },
            automaticAvailable = onAutomatic != null,
            leadingActions = listOf(
                MeasureAction("Voltar", "Voltar à câmera", MeasureIcon.BACK, action = onBack),
                MeasureAction("Régua", icon = MeasureIcon.RULER, selected = !areaMode,
                    action = { areaMode = false; points.clear(); automaticArea = null; saved = false; notice = null }),
                MeasureAction("Área", icon = MeasureIcon.AREA, selected = areaMode,
                    action = { areaMode = true; points.clear(); automaticArea = null; saved = false; notice = null }),
                MeasureAction("Auto", "Medir automaticamente no ambiente", MeasureIcon.AUTO,
                    selected = !calibrated, enabled = onAutomatic != null, action = { onAutomatic?.invoke() }),
                MeasureAction("Escala", "Definir escala da foto", MeasureIcon.SCALE,
                    action = { if (sheet == null && reference.size == 2) scaleDialog = true else farHelp = true }),
                MeasureAction(if (saved) "Salvo" else "Salvar", icon = MeasureIcon.SAVE,
                    enabled = result != null && !saved, action = { if (result != null) {
                        onSave(if (areaMode) "Área por pontos" else "Régua por pontos", "$resultWithMargin (estimativa por foto calibrada)")
                        saved = true
                    } })
            ),
            trailingActions = listOf(
                MeasureAction("Desfaz.", "Desfazer", MeasureIcon.UNDO, enabled = reference.isNotEmpty(), action = {
                    if (points.isNotEmpty()) points.removeAt(points.lastIndex)
                    else { scaleMm = null; sheetReady = false; referencePicking = true; if (reference.isNotEmpty()) reference.removeAt(reference.lastIndex) }
                    automaticArea = null; saved = false; notice = null
                }),
                MeasureAction("Refazer", icon = MeasureIcon.RESET, action = {
                    scaleMm = null; sheet = null; sheetReady = false; reference.clear(); points.clear(); automaticArea = null
                    resetKey++
                    referencePicking = false; saved = false; notice = null
                })
            ),
            referenceCaption = sheet?.label ?: scaleMm?.let { "REF ${length(it)}" },
            edgeCaption = { a, b -> scale?.distance(a,b)?.let(::length) },
            areaCaption = if (area != null) result else null,
            initialSeed = initialObjectSeed,
            referencePoints = if (sheet != null) 4 else 2,
            onReferenceComplete = {
                if (sheet == null) scaleDialog = true
                else {
                    val exact = snapToEdges(photo, PhotoScale.ordered(reference.toList()))
                    reference.clear(); reference.addAll(exact)
                    sheetReady = true; sheetTurned = false; referencePicking = false
                }
            },
            onChanged = { saved = false; notice = null },
            onAutomaticArea = { automaticArea = it },
            onNotice = { notice = it },
            onPointOptions = { pointOptions = true },
            modifier = Modifier.fillMaxSize()
        )
    }
    if (pointOptions) AlertDialog(
        onDismissRequest = { pointOptions = false },
        title = { Text("Tamanho do ponto") },
        text = { Column {
            Text("Use Fino para fios, quinas e detalhes pequenos. O tamanho do marcador não muda a escala da medida.")
            MeasurementPointSize.entries.forEach { choice ->
                FilterChip(selected = pointSize == choice, onClick = {
                    pointSize = choice
                    runCatching { preferences.pointSize = choice }
                    pointOptions = false
                }, label = { Text(choice.label) })
            }
            Text("Aproxime com dois dedos. Arraste uma ponta para abrir a lupa.", fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = { pointOptions = false }) { Text("Fechar") } }
    )
    // The choice only applies with the button, so closing the dialog keeps the current scale.
    var chosenSheet by remember(farHelp) { mutableStateOf(sheet) }
    if (farHelp) AlertDialog(
        onDismissRequest = { farHelp = false }, title = { Text("Escala da foto") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Escolha a referência que aparece na foto:")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = chosenSheet == null, onClick = { chosenSheet = null }, label = { Text("Linha") })
                ReferenceSheet.entries.forEach { choice ->
                    FilterChip(selected = chosenSheet == choice, onClick = { chosenSheet = choice }, label = { Text(choice.label) })
                }
            }
            if (chosenSheet != null) Text("Toque nos quatro cantos, em qualquer ordem. A foto inclinada também é corrigida. A referência precisa estar no mesmo plano do objeto.\n\nAs medidas dos lados aparecem em amarelo. Se estiverem trocadas, volte aqui para corrigir.")
            else Text("Na foto, marque uma linha sobre uma referência de tamanho conhecido e informe seu valor. A referência precisa estar no mesmo plano do objeto.\n\nPara medir sem digitar um tamanho, use Auto no ambiente. O zoom e o ponto fino ajudam a ajustar as pontas.")
            if (sheetReady && chosenSheet == sheet) OutlinedButton(onClick = {
                sheetTurned = !sheetTurned; farHelp = false; saved = false; notice = null
            }) { Text("Trocar os lados") }
        } },
        confirmButton = { TextButton(onClick = { farHelp = false; sheet = chosenSheet; referencePicking = true; reference.clear(); scaleMm = null; sheetReady = false; notice = null }) { Text("Marcar referência") } },
        dismissButton = { if (onAutomatic != null) TextButton(onClick = { farHelp = false; onAutomatic() }) { Text("Usar Auto") } }
    )
    if (scaleDialog) AlertDialog(
        onDismissRequest = { scaleDialog = false },
        title = { Text("Quanto mede a linha amarela?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Informe o tamanho real da referência. A câmera precisa dessa escala para calcular centímetros e área.")
                OutlinedTextField(known,{ known = it },label = { Text("Medida da referência") },singleLine = true,keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Row { LengthUnit.entries.forEach { choice -> FilterChip(selected = unit == choice,onClick = { unit = choice },label = { Text(choice.label) }) } }
                Text("Ou use o diâmetro de uma moeda:", fontSize = 12.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(BrazilianCoin.entries) { coin -> OutlinedButton(onClick = { known = coin.diameterMm.toString(); unit = LengthUnit.MILLIMETERS }) { Text(coin.label) } }
                }
                if (span != null && !ReferenceMarkQuality.isReadable(span)) Text("Referência curta demais. Refaça os pontos mais afastados.",color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = {
            scaleMm = PhotoCalibration.manualReferenceMillimeters(known,unit)
            saved = false; notice = null; scaleDialog = false; referencePicking = false
        },enabled = span != null && ReferenceMarkQuality.isReadable(span) && PhotoCalibration.manualReferenceMillimeters(known,unit) != null) { Text("Aplicar escala") } },
        dismissButton = { TextButton(onClick = { scaleDialog = false }) { Text("Voltar à foto") } }
    )
}

/** Fits the touched corners to the visible edges of the sheet; unclear edges keep the touch. */
private fun snapToEdges(photo: Bitmap, corners: List<NormalizedPoint>): List<NormalizedPoint> {
    val radius = (maxOf(photo.width, photo.height) * .008).coerceIn(4.0, 24.0)
    return ContourEdgeRefinement.refine(corners.map { it.x.toDouble() * photo.width to it.y.toDouble() * photo.height },
        photo.width, photo.height, radius) { x, y ->
        val color = photo.getPixel(x, y)
        (299 * ((color ushr 16) and 255) + 587 * ((color ushr 8) and 255) + 114 * (color and 255)) / 1000
    }.map { (x, y) -> NormalizedPoint((x / photo.width).toFloat().coerceIn(0f, 1f), (y / photo.height).toFloat().coerceIn(0f, 1f)) }
}
