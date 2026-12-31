package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.data.ArchitectProjectManager
import br.com.medidor.app.domain.OpeningMagnet
import br.com.medidor.app.domain.PlanFloorPose
import br.com.medidor.app.domain.PlanSide
import br.com.medidor.app.domain.PlanTool
import br.com.medidor.app.domain.WallEnd

private val MoreTools = mapOf(PlanTool.PLAN to "Planta", PlanTool.SCALE to "Escala", PlanTool.FLOORS to "Andares",
    PlanTool.EXPORT to "Exportar", PlanTool.PROJECT to "Projeto")

/**
 * Plan editor laid out like the camera screens: the plan takes the space above and every control
 * stays in the dock below, which can be hidden. [analyze] turns a photo that has just arrived into
 * its model without any other touch; [onAnalysisStart] tells that it does not have to be done again.
 * [onScan] brings a plan for the open floor, and [onNewFloor] one for the floor above the last one.
 */
@Composable
fun ArchitectScreen(onBack: () -> Unit, onScan: () -> Unit, onNewFloor: () -> Unit, analyze: Boolean = false,
                    onAnalysisStart: () -> Unit = {}) {
    val context = LocalContext.current
    val editor = remember(context) {
        PlanEditorState(ArchitectPlanStore(context.applicationContext), ArchitectProjectManager(context.applicationContext))
    }
    val floor = editor.floor
    val bitmap = remember(floor.imageFile) { editor.storage.readImage(floor.imageFile) }
    val view = remember(bitmap) { PlanViewState() }
    val orbit = remember { OrbitView() }
    val density = LocalDensity.current
    val hand = remember(view, density) { with(density) { OpeningHand(reach = 28.dp.toPx(), lift = 52.dp.toPx()) } }
    val analysis = rememberPlanAnalysis()
    val drag = remember(floor, editor.walls.selected) { mutableStateOf<CornerDrag?>(null) }
    val model = rememberSaveable(saver = ModelOptions.Saver) { ModelOptions() }
    var showMeasurements by rememberSaveable { mutableStateOf(true) }
    var showPieces by rememberSaveable { mutableStateOf(true) }
    var confirmClear by remember { mutableStateOf(false) }
    var deletingFloor by remember { mutableStateOf(false) }
    val tool = editor.tool
    val placing = tool == PlanTool.OPENINGS
    fun addFloor() { if (editor.canAddFloor()) onNewFloor() }
    LaunchedEffect(Unit) {
        if (analyze && bitmap != null) analysis.start(editor, bitmap)
        if (analyze) onAnalysisStart()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF14251F)).imePadding()) {
        val dockLimit = maxHeight * .6f
        val roomy = maxWidth >= 380.dp
        DockTheme {
            if (confirmClear) ClearWallsDialog(onDismiss = { confirmClear = false }) {
                confirmClear = false
                editor.edit(editor.walls.clear(editor.floor))
            }
            if (deletingFloor) DeleteFloorDialog(editor.project.floors, editor.floorIndex,
                onDelete = { deletingFloor = false; editor.deleteFloor(it) }, onClose = { deletingFloor = false })
            Column(Modifier.fillMaxSize()) {
                EditorBar(editor.project, editor.floorIndex, editor::chooseFloor, { addFloor() }, enabled = !analysis.busy,
                    onDeleteFloor = { deletingFloor = true },
                    history = listOf(MeasureAction("Desfazer", icon = MeasureIcon.UNDO, enabled = editor.canUndo, action = editor::undo),
                        MeasureAction("Refazer", icon = MeasureIcon.REDO, enabled = editor.walls.canRedo, action = editor::redo)),
                    pieces = MeasureAction("Peças", "Portas e janelas para colocar", MeasureIcon.PLUS, selected = placing && showPieces) {
                        showPieces = !placing || !showPieces
                        if (!placing) editor.open(PlanTool.OPENINGS)
                    })
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    Box(Modifier.fillMaxHeight().weight(1f).semantics { contentDescription = "Área da planta" },
                        contentAlignment = Alignment.Center) {
                        when {
                            tool == PlanTool.MODEL || tool == PlanTool.EXPORT ->
                                PlanModelCanvas(rememberPlanModel(editor.project, model.allFloors), orbit, Modifier.fillMaxSize(), model.lines, model.finish)
                            bitmap == null -> EmptyPlan(editor, onScan)
                            else -> EditorPlan(bitmap, editor, view, drag, hand, showMeasurements)
                        }
                        if (tool == PlanTool.FRONT) FrontArrows(editor::markFront)
                        if (analysis.busy) PlanAnalysisProgress()
                    }
                    if (placing && showPieces) PiecePanel(editor, hand, view)
                }
                MeasurementDock(
                    title = tool.title,
                    message = editor.message ?: hint(editor, bitmap, view, drag.value, hand),
                    modifier = Modifier.heightIn(max = dockLimit),
                    collapsedAction = quickActions(editor, analysis, bitmap, hand, cameraAction(editor)).take(if (roomy) 3 else 2).takeIf { it.isNotEmpty() }
                        ?.let { actions -> { MeasurementQuickActions(actions) } },
                    needsControls = tool == PlanTool.SCALE &&
                        (editor.marks.size == 2 || editor.marks.isEmpty() && floor.scaleEstimated) || tool == PlanTool.EXPORT,
                    shortToggle = tool == PlanTool.MODEL
                ) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (tool in MoreTools) Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MoreTools.forEach { (item, label) ->
                                FilterChip(selected = tool == item, onClick = { editor.open(item) },
                                    label = { Text(label) })
                            }
                        }
                        when (tool) {
                            PlanTool.DRAW, PlanTool.ADJUST ->
                                WallPanel(floor, editor.walls, editor::edit, onClear = { confirmClear = true })
                            PlanTool.OPENINGS -> OpeningPanel(editor, hand)
                            PlanTool.ROOMS -> RoomPanel(editor)
                            PlanTool.SCALE -> ScalePanel(editor)
                            PlanTool.MODEL -> ModelPanel(editor, orbit, model, onDeleteFloor = { deletingFloor = true })
                            PlanTool.EXPORT -> ProjectExportControls(editor.project, editor.manager) { editor.message = it }
                            PlanTool.PLAN -> PlanPanel(editor, view, bitmap != null, onScan,
                                showMeasurements, { showMeasurements = it })
                            PlanTool.RECOGNIZE -> if (bitmap != null)
                                PlanAnalysisPanel(editor, analysis, bitmap)
                            PlanTool.PERSPECTIVE -> if (bitmap != null) PerspectivePanel(editor, bitmap)
                            PlanTool.FLOORS -> FloorsPanel(editor, onNewFloor = { addFloor() }, onDeleteFloor = { deletingFloor = true })
                            PlanTool.FRONT -> Unit
                            PlanTool.POSITION -> PositionPanel(editor)
                            PlanTool.STAIR -> StairPanel(editor)
                            PlanTool.PROJECT -> ProjectPanel(editor)
                        }
                    }
                    MeasurementToolRow(editorTools(editor, onBack), columns = 7)
                }
            }
            HeldOpeningLayer(hand, view, floor)
        }
    }
}

private fun editorTools(editor: PlanEditorState, onBack: () -> Unit): List<MeasureAction> {
    fun item(label: String, icon: MeasureIcon, target: PlanTool) =
        MeasureAction(label, target.title, icon, selected = editor.tool == target) { editor.open(target) }
    val main = listOf(
        item("Paredes", MeasureIcon.EDIT, PlanTool.DRAW),
        item("Ajustar", MeasureIcon.MOVE, PlanTool.ADJUST),
        item("Portas", MeasureIcon.DOOR, PlanTool.OPENINGS),
        item("Áreas", MeasureIcon.PLAN, PlanTool.ROOMS),
        item("3D", MeasureIcon.MODEL, PlanTool.MODEL)
    )
    return listOf(MeasureAction("Voltar", icon = MeasureIcon.BACK, action = onBack)) + main +
        MeasureAction("Mais", "Planta, escala, andares, exportar e projeto", MeasureIcon.MORE, selected = main.none { it.selected }) {
            editor.open(PlanTool.PLAN)
        }
}

/** What each tool needs most while the buttons are hidden. */
private fun quickActions(
    editor: PlanEditorState, analysis: PlanAnalysis, bitmap: Bitmap?, hand: OpeningHand, camera: MeasureAction
): List<MeasureAction> {
    val session = editor.walls
    return when (editor.tool) {
        PlanTool.DRAW -> listOf(MeasureAction("Terminar", "Terminar de desenhar", MeasureIcon.DONE,
            enabled = session.chain != null) { editor.select(session.stopDrawing()) })
        PlanTool.ADJUST -> listOf(MeasureAction("Excluir", "Excluir parede", MeasureIcon.DELETE,
            enabled = session.selected in editor.floor.walls.indices) { editor.edit(session.deleteSelected(editor.floor)) })
        PlanTool.OPENINGS -> {
            val selected = hand.selected(editor.floor)
            listOf(MeasureAction("Excluir", "Excluir porta ou janela", MeasureIcon.DELETE, enabled = selected != null) {
                selected?.let { editor.edit(editor.floor.copy(openings = editor.floor.openings - it)) }
            })
        }
        // With all of them there would be no room for the title on a small phone.
        PlanTool.POSITION -> positionActions(editor).drop(2)
        // Walls that already exist are only replaced after a warning, which is with the other buttons.
        PlanTool.RECOGNIZE -> if (bitmap == null || editor.floor.walls.isNotEmpty() || analysis.busy) emptyList() else listOf(
            MeasureAction("Desenhar", "Desenhar eu mesmo", MeasureIcon.EDIT) { editor.open(PlanTool.DRAW) },
            MeasureAction("Analisar", "Analisar planta", MeasureIcon.MODEL, selected = true) { analysis.start(editor, bitmap) })
        // Where there is only room for two, the size or the place that still has to be checked goes before the rest.
        PlanTool.MODEL -> listOfNotNull(
            MeasureAction("Ajustar", "Corrigir as paredes", MeasureIcon.EDIT) { editor.open(PlanTool.ADJUST) },
            if (editor.floor.scaleEstimated) MeasureAction("Tamanho", "Ajustar o tamanho", MeasureIcon.RULER) { editor.open(PlanTool.SCALE) }
            else if (editor.floorIndex > 0) MeasureAction("Posição", "Posição do andar", MeasureIcon.MOVE) { editor.openPosition() }
            else null,
            camera, exportAction(editor))
        else -> emptyList()
    }
}

/** The plan, reading each touch according to the current tool. */
@Composable
private fun EditorPlan(
    bitmap: Bitmap, editor: PlanEditorState, view: PlanViewState, drag: MutableState<CornerDrag?>,
    hand: OpeningHand, showMeasurements: Boolean
) {
    val floor = editor.floor
    val tool = editor.tool
    val session = editor.walls
    val marks = editor.marks
    val preview = drag.value?.preview
    val found = editor.rooms
    val room = editor.selectedRoom
    val rooms = remember(found, room, tool) { if (tool == PlanTool.ROOMS) RoomLayer(floor, found, room) else null }
    val editsWalls = tool == PlanTool.DRAW || tool == PlanTool.ADJUST
    val placing = tool == PlanTool.OPENINGS
    val opening = if (placing) hand.selected(floor) else null
    val haptics = LocalHapticFeedback.current
    // The plan stays and the floor below moves under it, the same as the finger.
    var slid by remember(floor) { mutableStateOf(Offset.Zero) }
    val positioning = tool == PlanTool.POSITION
    val below = remember(floor, slid, positioning) {
        editor.project.floors.getOrNull(editor.floorIndex - 1)?.takeIf { positioning }
            ?.let { PlanFloorPose.seenFrom(PlanFloorPose.slid(floor, slid.x.toDouble(), slid.y.toDouble()), it) }.orEmpty()
    }
    PlanViewer(
        bitmap = bitmap,
        floor = when {
            preview != null -> preview
            placing -> hand.without(floor)
            tool == PlanTool.SCALE && marks.size == 2 -> floor.copy(referenceStart = marks[0], referenceEnd = marks[1])
            else -> floor
        },
        state = view,
        modifier = Modifier.fillMaxSize(),
        pending = if (tool == PlanTool.SCALE || tool == PlanTool.STAIR) marks.singleOrNull() else session.chain?.from,
        perspectiveCorners = if (tool == PlanTool.PERSPECTIVE) marks else emptyList(),
        // Only the line that gives the scale: the walls would hide it, and their lengths are about to change.
        showLines = tool != PlanTool.SCALE,
        showMeasurements = showMeasurements && tool != PlanTool.ROOMS && tool != PlanTool.RECOGNIZE && tool != PlanTool.PERSPECTIVE &&
            tool != PlanTool.SCALE && tool != PlanTool.FRONT && tool != PlanTool.STAIR && !positioning,
        // Distances of an opening are measured from the marked end of its wall.
        handles = if (opening != null && hand.held == null) WallHandles(opening.wallIndex, WallEnd.START)
            else if (!editsWalls) null else wallHandles(floor, session, drag.value, draggable = tool == PlanTool.ADJUST,
            onDrag = { drag.value = it }, onDrop = {
                // The last position can be newer than the last frame drawn.
                drag.value?.let { editor.edit(session.moveCorner(floor, it.end, it.snap.point)) }
                drag.value = null
            }),
        draftOpening = if (placing) hand.target(floor, view) else null,
        selectedOpening = opening?.let(floor.openings::indexOf)?.takeIf { hand.held == null },
        pick = if (!placing) null else OpeningPick(
            onStart = { touch, finger ->
                hand.take(floor, touch, finger, view).also { taken ->
                    if (taken) {
                        editor.message = null
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
            },
            onMove = hand::move, onDrop = { editor.drop(hand, view) }, onCancel = hand::release),
        rooms = rooms,
        below = below,
        oneFingerPan = true,
        slide = if (positioning) PlanSlide(onSlide = { slid += it }, onEnd = { editor.slideBelow(slid.x.toDouble(), slid.y.toDouble()) }) else null,
        onTap = { touch ->
            when (tool) {
                PlanTool.DRAW -> editor.edit(session.draw(floor, touch.point, touch.tolerance))
                PlanTool.ADJUST -> editor.select(session.select(floor, touch.point, touch.tolerance))
                PlanTool.OPENINGS -> {
                    val chosen = hand.armed
                    val placed = hand.placeArmed(floor, touch)
                    editor.message = null
                    when {
                        chosen == null -> hand.select(OpeningMagnet.at(floor, touch.point, touch.tolerance)?.let(floor.openings::get))
                        placed != null -> editor.put(placed, null, hand)
                        else -> editor.message = "Não há parede com espaço livre perto desse ponto."
                    }
                }
                PlanTool.ROOMS -> editor.selectRoom(touch.point)
                PlanTool.SCALE -> editor.mark(touch.point, limit = 2)
                PlanTool.STAIR -> editor.markStair(touch.point)
                PlanTool.PERSPECTIVE -> if (marks.size < 4) editor.mark(touch.point, limit = 4)
                PlanTool.FRONT -> PlanSide.nearest(floor, touch.point)?.let(editor::markFront)
                PlanTool.RECOGNIZE, PlanTool.POSITION, PlanTool.MODEL, PlanTool.PLAN, PlanTool.FLOORS, PlanTool.EXPORT, PlanTool.PROJECT -> Unit
            }
        }
    )
}

@Composable
private fun EmptyPlan(editor: PlanEditorState, onScan: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Comece pela planta deste andar", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(if (editor.floor.imageFile == null) "Escaneie a planta impressa, traga um arquivo do celular ou use um cômodo " +
                "medido no Scanner 3D."
            else "A imagem da planta não pôde ser aberta. Traga-a de novo para continuar editando.",
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        PlanImportControls(editor, onScan)
    }
}

@Composable
private fun ClearWallsDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Apagar paredes deste andar?") },
        text = { Text("As portas e janelas saem junto. A planta e a escala serão mantidas.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Apagar paredes") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

private fun hint(
    editor: PlanEditorState, bitmap: Bitmap?, view: PlanViewState, drag: CornerDrag?, hand: OpeningHand
): String {
    val floor = editor.floor
    val session = editor.walls
    val marks = editor.marks.size
    val selected = session.selected
    return session.notice ?: when (editor.tool) {
        PlanTool.DRAW -> if (session.chain != null) "Toque no fim da parede. A próxima continua daí."
            else "Toque onde a parede começa. Perto de um canto ou parede, o ponto encaixa sozinho."
        PlanTool.ADJUST -> when {
            drag != null -> drag.snap.kind.label.ifEmpty { "Posição livre" } + ". Solte para confirmar."
            selected == null -> "Toque na parede que você quer ajustar."
            else -> "Arraste uma ponta ou digite a medida. A ponta com o quadrado fica parada."
        }
        PlanTool.OPENINGS -> openingHint(floor, hand, view)
        PlanTool.ROOMS -> roomHint(editor.rooms, editor.selectedRoom)
        PlanTool.SCALE -> when (marks) {
            0 -> if (floor.scaleEstimated) "Digite a medida certa da linha marcada, ou toque nas duas pontas de uma medida que você conhece."
                else if (floor.calibrated) "Escala marcada. Para refazer, toque nas duas pontas de outra medida conhecida."
                else "Toque nas duas pontas de uma medida que você conhece, como a largura de um cômodo."
            1 -> "Agora toque na outra ponta."
            else -> "Digite a distância real entre os dois pontos e toque em Aplicar."
        }
        PlanTool.PERSPECTIVE -> if (marks == 4) "Confira o tamanho da folha e toque em Corrigir. A escala será marcada de novo."
            else "Toque no canto da folha: " + listOf("superior esquerdo", "superior direito", "inferior direito",
                "inferior esquerdo")[marks] + " (${marks + 1} de 4)."
        PlanTool.FRONT -> if (editor.joining == editor.floorIndex) "E no ${floor.title}, onde fica essa mesma frente? Toque na seta."
            else "Onde fica a frente da casa no ${floor.title}? Toque na seta."
        PlanTool.STAIR -> when {
            marks == 1 -> "Agora toque no canto oposto da escada."
            floor.stair == null -> "Toque num canto da escada do ${floor.title}. Ela fica no mesmo lugar nos andares que liga."
            else -> "A escada está marcada em roxo. Para corrigir, toque em dois cantos opostos dela."
        }
        PlanTool.POSITION -> "As linhas laranja são as paredes do andar de baixo. Arraste até ficarem no lugar certo."
        PlanTool.RECOGNIZE -> "O app encontra paredes, portas e janelas e monta o 3D. Use plantas em preto e branco."
        PlanTool.MODEL -> editor.looseFloor?.let { "O ${it.title} está fora do andar de baixo. Toque em Alinhar andares." }
            ?: editor.areaText() ?: "Arraste para girar. Use dois dedos para aproximar ou afastar."
        PlanTool.PLAN -> if (bitmap == null) "Este andar ainda não tem planta."
            else "Use dois dedos para ampliar. Com a planta ampliada, arraste para mover."
        PlanTool.FLOORS -> "Troque de andar pelos números no alto. A lixeira ao lado deles exclui um."
        PlanTool.EXPORT -> "PDF para imprimir em escala, DXF para AutoCAD e OBJ para programas de 3D. As medidas são estimadas pela imagem."
        PlanTool.PROJECT -> "Projetos salvos neste aparelho e backup."
    }
}
