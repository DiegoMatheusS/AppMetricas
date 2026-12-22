package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.data.ArchitectProjectManager
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanGuide
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanRoom
import br.com.medidor.app.domain.PlanRooms
import br.com.medidor.app.domain.PlanSheetGeometry
import br.com.medidor.app.domain.PlanTool
import br.com.medidor.app.domain.SheetSize
import br.com.medidor.app.domain.WallSession
import br.com.medidor.app.domain.WallStep

/** Project open in the editor. Every change is saved first and shown only if that worked. */
@Stable
internal class PlanEditorState(val storage: ArchitectPlanStore, val manager: ArchitectProjectManager) {
    var projectId by mutableStateOf(manager.activeId()); private set
    var project by mutableStateOf(storage.load()); private set
    var walls by mutableStateOf(WallSession()); private set
    /** Points tapped for the scale or for the corners of the sheet, not saved yet. */
    var marks by mutableStateOf<List<PlanPoint>>(emptyList()); private set
    /** Result or problem of the last action; replaces the usual hint until the next one. */
    var message by mutableStateOf(damageWarning())

    val floorIndex: Int get() = project.selectedFloor
    val floor: PlanFloor get() = project.floors[floorIndex]

    /** Closed areas of the current floor, found again whenever its walls change. */
    val rooms: PlanRooms by derivedStateOf { PlanRooms.find(floor) }
    /** Touched inside the room being named. */
    private var roomPoint by mutableStateOf<PlanPoint?>(null)
    val selectedRoom: PlanRoom? get() = roomPoint?.let(rooms::at)

    var tool by mutableStateOf(PlanTool.starting(floor)); private set

    /** Set while the person follows the way from a photo to its model; choosing another tool ends it. */
    var guide by mutableStateOf<PlanGuide?>(null); private set

    fun followGuide() {
        val step = PlanGuide.next(floor) ?: return
        open(step.tool)
        guide = step
        if (step == PlanGuide.MODEL) message = PlanGuide.summary(floor)
    }

    /** The guide goes straight to the model; without it the suggested walls stay on the plan. */
    fun use(suggestions: PlanRecognitionState) {
        if (!edit(suggestions.preview(floor))) return
        suggestions.discard("Sugestões aplicadas. Ajuste paredes e aberturas no editor.")
        if (guide != null) followGuide()
    }

    fun open(target: PlanTool) {
        guide = null
        val choice = PlanTool.open(target, floor)
        tool = choice.tool
        message = choice.reason
        marks = emptyList()
        roomPoint = null
        walls = walls.stopDrawing()
    }

    fun select(session: WallSession) {
        walls = session
        message = null
    }

    fun edit(step: WallStep) {
        val before = floor.walls
        if (step.floor != floor && !save(step.floor)) return
        // Undoing can bring back a wall that was being drawn; only the drawing tool goes on with it.
        select(if (tool == PlanTool.DRAW || step.session.chain == null) step.session else step.session.stopDrawing())
        if (tool == PlanTool.DRAW && floor.walls.size > before.size) message = closedBy(floor.walls.lastIndex)
    }

    /** The area is the first thing to check after closing a room. */
    private fun closedBy(wall: Int): String? {
        val closed = rooms.all.filter { wall in it.walls }.map { "${formatMeters(it.areaM2)} m²" }
        return if (closed.isEmpty()) null else (if (closed.size == 1) "Cômodo fechado: " else "Cômodos fechados: ") +
            closed.joinToString(" e ") + ". Dê um nome em Áreas."
    }

    fun selectRoom(point: PlanPoint) {
        roomPoint = point
        message = null
    }

    fun selectRoom(room: PlanRoom) = selectRoom(PlanRooms.center(floor, room))

    fun renameRoom(name: String) {
        selectedRoom?.let { edit(PlanRooms.rename(floor, it, name)) }
    }

    /** For everything that is not drawn wall by wall. */
    fun edit(next: PlanFloor): Boolean {
        val session = walls.record(floor, next)
        return save(next).also { saved -> if (saved) select(session) }
    }

    fun mark(point: PlanPoint, limit: Int) {
        marks = if (marks.size < limit) marks + point else listOf(point)
        message = null
    }

    fun removeMark() { marks = marks.dropLast(1) }

    /** A line marked now, or the one already saved, is [meters] long. */
    fun calibrate(meters: Double) {
        val start = marks.getOrNull(0) ?: floor.referenceStart
        val end = marks.getOrNull(1) ?: floor.referenceEnd
        val next = if (start == null || end == null || marks.size == 1) null
            else floor.copy(referenceStart = start, referenceEnd = end, knownMeters = meters).takeIf { it.calibrated }
        if (next == null) message = "Toque nas duas pontas da medida, afastadas uma da outra."
        else if (edit(next)) { if (guide != null) followGuide() else open(PlanTool.starting(next)) }
    }

    fun setLandmark(point: PlanPoint) {
        val next = if (tool == PlanTool.FIRST_LANDMARK) floor.copy(alignmentPoint = point)
            else floor.copy(secondAlignmentPoint = point)
        if (edit(next)) {
            open(PlanTool.FLOORS)
            message = "Ponto marcado em ${floor.title}. Marque o mesmo ponto nos outros andares."
        }
    }

    fun chooseFloor(index: Int) {
        if (index != floorIndex) show(project.copy(selectedFloor = index))
    }

    /** [copy] repeats the walls and image of the current floor on the new one. */
    fun addFloor(copy: Boolean) {
        val title = "Andar ${project.floors.size + 1}"
        val next = if (copy) floor.copy(title = title) else PlanFloor(title)
        show(project.copy(floors = project.floors + next, selectedFloor = project.floors.size))
    }

    /** The scale, the walls and everything marked over the previous image no longer apply. */
    fun replaceImage(image: Bitmap, sheet: SheetSize? = null) {
        val name = storage.saveImage(image)
        if (edit(PlanSheetGeometry.replaceImage(floor, name, image.width, image.height, sheet)))
            open(PlanTool.starting(floor))
    }

    private fun damageWarning(): String? = if (storage.isIntact()) null
        else "Parte do projeto salvo não pôde ser lida. Antes da próxima alteração, o app guarda uma cópia dos dados " +
            "originais, que pode ser exportada em Mais > Projeto."

    /** After another project was opened or a backup was restored. */
    fun reload() {
        projectId = manager.activeId()
        project = storage.load()
        restart()
        message = damageWarning()
    }

    private fun show(next: ArchitectPlan) {
        if (save(next)) restart()
    }

    private fun restart() {
        walls = WallSession()
        marks = emptyList()
        roomPoint = null
        message = null
        // Browsing floors or projects should not close the panel being used for it.
        if (tool != PlanTool.FLOORS && tool != PlanTool.PROJECT) tool = PlanTool.starting(floor)
    }

    private fun save(next: PlanFloor) =
        save(project.copy(floors = project.floors.toMutableList().apply { set(floorIndex, next) }))

    private fun save(next: ArchitectPlan): Boolean = try {
        storage.save(next)
        project = next
        true
    } catch (e: Exception) {
        message = "Não foi possível salvar o projeto: ${e.localizedMessage}"
        false
    }
}
