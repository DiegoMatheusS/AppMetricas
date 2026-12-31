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
import br.com.medidor.app.domain.FloorRectangle
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanFloorPose
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanRoom
import br.com.medidor.app.domain.PlanRooms
import br.com.medidor.app.domain.PlanSheetGeometry
import br.com.medidor.app.domain.PlanSide
import br.com.medidor.app.domain.PlanSize
import br.com.medidor.app.domain.PlanStair
import br.com.medidor.app.domain.PlanTool
import br.com.medidor.app.domain.SheetSize
import br.com.medidor.app.domain.StoreyFit
import br.com.medidor.app.domain.WallSession
import br.com.medidor.app.domain.WallStep
import br.com.medidor.app.domain.joinReach
import kotlin.math.abs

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

    /** The floor to put over the one below it once the front of the building, which someone chose to mark, is known on both. */
    var joining by mutableStateOf<Int?>(null); private set

    /** A floor out of the rectangle of the one below, to offer putting it there. */
    val looseFloor: PlanFloor? by derivedStateOf { StoreyFit.loose(project.floors)?.let(project.floors::get) }

    init { settle() }

    /** Projects can come with floors that were never put over the one below, which older versions left where their photos put them. */
    private fun settle() {
        if (!storage.isIntact()) return
        val floors = StoreyFit.settled(project.floors)
        if (floors != project.floors) save(project.copy(floors = floors))
    }

    fun open(target: PlanTool) {
        joining = null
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

    /** The last floor deleted and where it was, until it is brought back or another project is opened. */
    private var deleted by mutableStateOf<Pair<Int, PlanFloor>?>(null)
    private val canRestore get() = deleted != null && project.floors.size < ArchitectPlan.MAX_FLOORS

    val canUndo: Boolean get() = marks.isNotEmpty() || walls.canUndo || canRestore

    /** Takes back the last point marked or the last change of this floor, whatever tool is open. */
    fun undo() {
        if (marks.isNotEmpty()) return removeMark()
        // Deleting a floor starts the changes over, so whatever can be taken back came after it.
        if (!walls.canUndo && canRestore) return restoreFloor()
        edit(walls.undo(floor))
        // Taking back the whole analysis leaves nothing for the other tools.
        if (floor.walls.isEmpty() && tool != PlanTool.DRAW && tool !in WithoutWalls) open(PlanTool.starting(floor))
    }

    fun redo() {
        edit(walls.redo(floor))
        if (floor.walls.isNotEmpty() && tool == PlanTool.RECOGNIZE) open(PlanTool.MODEL)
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
            else PlanSize.corrected(floor, start, end, meters)
        if (next == null) message = "Toque nas duas pontas da medida, afastadas uma da outra."
        else if (edit(next)) {
            joinAgain()
            open(if (next.walls.isEmpty()) PlanTool.DRAW else PlanTool.MODEL)
            if (next.walls.isNotEmpty()) message = "Tamanho ajustado."
        }
    }

    /** The next step after the walls of a floor are known. It goes straight over the floor below, and the ones above over it. */
    fun openPlan(then: PlanTool = PlanTool.starting(floor)) {
        val lands = floorIndex > 0 && floor.walls.isNotEmpty() && project.floors[floorIndex - 1].walls.isNotEmpty()
        joinAgain()
        open(if (lands) PlanTool.MODEL else then)
        if (lands) message = landed(floorIndex)
    }

    /** Floors have to meet again after the walls or the size of one of them changed. */
    private fun joinAgain() {
        StoreyFit.stack(project.floors, floorIndex.coerceAtLeast(1))?.let { save(project.copy(floors = it.floors)) }
    }

    /** Puts every floor on the corners of the one below. */
    fun align() {
        for (index in 1..project.floors.lastIndex) {
            val result = StoreyFit.fit(project.floors, index) ?: return join(index)
            if (!save(project.copy(floors = result.floors))) return
        }
        message = "Andares alinhados pelos cantos de fora."
    }

    /** Puts a floor over the one below it. */
    fun join(index: Int = floorIndex) {
        if (index !in 1..project.floors.lastIndex) return
        val without = listOf(index - 1, index).firstOrNull { project.floors[it].walls.isEmpty() }
        if (without != null) {
            chooseFloor(without)
            open(PlanTool.RECOGNIZE)
            message = "Analise a planta do ${floor.title} para juntar os andares."
        } else place(index)
    }

    /** [upper] is the floor that takes its place once the front of [index] is known. */
    fun askFront(index: Int = floorIndex, upper: Int = index.coerceAtLeast(1)) {
        chooseFloor(index)
        open(PlanTool.FRONT)
        joining = upper.takeIf { it <= project.floors.lastIndex }
    }

    /** To move this floor over the one below. */
    fun openPosition() = if (project.floors[floorIndex - 1].walls.isEmpty()) join() else open(PlanTool.POSITION)

    fun markFront(side: PlanSide) {
        val upper = joining
        if (!edit(floor.copy(front = side))) return
        val missing = upper?.let { listOf(it - 1, it).firstOrNull { index -> project.floors[index].front == null } }
        when {
            upper == null -> open(PlanTool.MODEL)
            missing != null -> askFront(missing, upper)
            else -> join(upper)
        }
    }

    /** Two opposite corners, one touch each. With the stairs on both floors, the upper one goes over the ones below. */
    fun markStair(point: PlanPoint) {
        val from = marks.singleOrNull() ?: return mark(point, limit = 2)
        if (minOf(abs(from.x - point.x) * floor.imageWidth, abs(from.y - point.y) * floor.imageHeight) < floor.joinReach) {
            message = "Toque no canto oposto, na diagonal da escada."
            return
        }
        marks = emptyList()
        if (!edit(floor.copy(stair = PlanStair(from, point)))) return
        joinAgain()
        val missing = listOf(floorIndex - 1, floorIndex + 1).firstOrNull { index ->
            project.floors.getOrNull(index)?.let { it.walls.isNotEmpty() && it.stair == null } == true
        }
        message = when {
            missing != null -> "Escada marcada. Marque também no ${project.floors[missing].title}, nos números do alto."
            floorIndex > 0 -> landed(floorIndex)
            else -> "Escada marcada."
        }
    }

    fun removeStair() {
        if (edit(floor.copy(stair = null))) joinAgain()
    }

    private fun place(index: Int) {
        val result = StoreyFit.stack(project.floors, index) ?: return
        if (!save(project.copy(floors = result.floors, selectedFloor = index))) return
        open(PlanTool.MODEL)
        message = landed(index)
    }

    /** Where the floor [index] is now and how big it is, to be checked at a glance. */
    private fun landed(index: Int): String {
        val floor = project.floors[index]
        val size = StoreyFit.rectangle(floor)?.let { " ${rectangleText(it)}." }.orEmpty()
        val stairs = StoreyFit.stairGap(project.floors[index - 1], floor)?.let {
            if (it <= StoreyFit.SAME_STAIR) " Escada sobre escada." else " As escadas ficaram a ${formatMeters(it)} m uma da outra: confira."
        }.orEmpty()
        return "${floor.title} encaixado sobre o ${project.floors[index - 1].title}.$stairs$size" +
            if (floor.scaleEstimated) " Tamanho estimado." else ""
    }

    /** The size of the open floor and, with more of them, the area of all together. */
    fun areaText(): String? {
        val own = StoreyFit.rectangle(floor) ?: return null
        val all = project.floors.mapNotNull(StoreyFit::rectangle)
        return "${floor.title}: ${rectangleText(own)}." + (if (all.size < 2) "" else
            " ${all.size} andares: ${formatMeters(all.sumOf { it.areaM2 })} m².") + if (floor.scaleEstimated) " Tamanho estimado." else ""
    }

    private fun rectangleText(size: FloorRectangle) =
        "${formatMeters(size.width)} × ${formatMeters(size.depth)} m = ${formatMeters(size.areaM2)} m²"

    /** The plan of the floor below was dragged by [across] and [down] pixels of the image of this one. */
    fun slideBelow(across: Double, down: Double) {
        val below = project.floors.getOrNull(floorIndex - 1) ?: return
        moveByHand(StoreyFit.snapped(below, PlanFloorPose.slid(floor, across, down)))
    }

    /** From now on the app leaves the floor where the person put it, until it is aligned again. */
    fun moveByHand(moved: PlanFloor) = edit(moved.copy(movedByHand = true))

    /** A quarter of a turn, for a plan drawn to another side. */
    fun turnOverBelow() {
        val result = StoreyFit.quarterTurned(project.floors, floorIndex) ?: return
        if (save(project.copy(floors = result.floors))) message = null
    }

    fun chooseFloor(index: Int) {
        if (index != floorIndex) show(project.copy(selectedFloor = index))
    }

    /** [copy] repeats the walls and image of the current floor on the new one. */
    fun addFloor(copy: Boolean) {
        val next = project.nextFloor()
        show(project.copy(floors = project.floors + if (copy) floor.copy(title = next.title) else next, selectedFloor = project.floors.size))
    }

    /** False when the plan of the last floor still has to be analyzed: the next one stands on its walls. */
    fun canAddFloor(): Boolean {
        val top = project.floors.last()
        if (top.walls.isNotEmpty()) return true
        chooseFloor(project.floors.lastIndex)
        open(PlanTool.starting(top))
        message = "Primeiro ${if (top.imageFile == null) "traga" else "analise"} a planta do ${top.title}. O próximo andar fica sobre as paredes dele."
        return false
    }

    fun deleteFloor(index: Int) {
        if (project.floors.size < 2) return
        val gone = index to (project.floors.getOrNull(index) ?: return)
        if (!show(project.without(index))) return
        deleted = gone
        message = "${gone.second.title} excluído. Desfazer traz de volta."
    }

    private fun restoreFloor() {
        val (index, floor) = deleted ?: return
        if (!show(project.with(index, floor))) return
        deleted = null
        message = "${this.floor.title} de volta."
    }

    /** The scale, the walls and everything marked over the previous image no longer apply. */
    fun replaceImage(image: Bitmap, sheet: SheetSize? = null) {
        val name = storage.saveImage(image)
        if (edit(PlanSheetGeometry.replaceImage(floor, name, image.width, image.height, sheet))) openPlan()
    }

    private fun damageWarning(): String? = if (storage.isIntact()) null
        else "Parte do projeto salvo não pôde ser lida. Antes da próxima alteração, o app guarda uma cópia dos dados " +
            "originais, que pode ser exportada em Mais > Projeto."

    /** After another project was opened or a backup was restored. */
    fun reload() {
        projectId = manager.activeId()
        project = storage.load()
        settle()
        deleted = null
        restart()
        message = damageWarning()
    }

    private fun show(next: ArchitectPlan): Boolean = save(next).also { saved -> if (saved) restart() }

    private fun restart() {
        walls = WallSession()
        marks = emptyList()
        roomPoint = null
        message = null
        joining = null
        // Browsing floors or projects should not close the panel being used for it, nor the tool that works on every floor.
        val stays = tool in setOf(PlanTool.FLOORS, PlanTool.PROJECT, PlanTool.MODEL, PlanTool.EXPORT, PlanTool.OPENINGS, PlanTool.ROOMS, PlanTool.STAIR) &&
            PlanTool.open(tool, floor).tool == tool
        if (!stays) tool = PlanTool.starting(floor)
    }

    /** A new measure for the same walls is also about the floors that were joined to this one. */
    private fun save(next: PlanFloor) = save(project.copy(floors =
        if (next.walls == floor.walls && next.imageFile == floor.imageFile) StoreyFit.resized(project.floors, floorIndex, next)
        else project.floors.toMutableList().apply { set(floorIndex, next) }))

    private fun save(next: ArchitectPlan): Boolean = try {
        storage.save(next)
        project = next
        true
    } catch (e: Exception) {
        message = "Não foi possível salvar o projeto: ${e.localizedMessage}"
        false
    }

    private companion object {
        /** What can be open on a floor that has no walls. */
        val WithoutWalls = setOf(PlanTool.RECOGNIZE, PlanTool.SCALE, PlanTool.PERSPECTIVE, PlanTool.PLAN, PlanTool.FLOORS, PlanTool.PROJECT)
    }
}
