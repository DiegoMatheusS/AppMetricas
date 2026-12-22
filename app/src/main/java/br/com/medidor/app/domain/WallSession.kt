package br.com.medidor.app.domain

data class WallLayout(val walls: List<PlanWall>, val openings: List<PlanOpening>)

/** [floor] is what has to be saved; [session] only becomes current after that succeeds. */
data class WallStep(val session: WallSession, val floor: PlanFloor)

/** What the person is doing with the walls of one floor, separate from the saved project. */
data class WallSession(
    val selected: Int? = null,
    /** End of the selected wall that stays in place when its length is typed. */
    val fixed: WallEnd = WallEnd.START,
    /** Where the next wall starts while walls are drawn one after the other. */
    val chainFrom: PlanPoint? = null,
    val notice: String? = null,
    val history: EditHistory<WallLayout> = EditHistory()
) {
    /** First tap starts a wall and each following tap ends one. Reaching an existing wall ends the sequence. */
    fun draw(floor: PlanFloor, touch: PlanPoint, tolerance: Double): WallStep {
        if (!floor.calibrated) return refuse(floor, WallRefusal.NO_SCALE)
        val from = chainFrom
            ?: return WallStep(copy(chainFrom = WallSnapping.snap(floor, touch, tolerance).point,
                selected = null, notice = null), floor)
        if (floor.pixel(from).distanceTo(floor.pixel(touch)) <= tolerance) return WallStep(stopDrawing(), floor)
        val end = WallSnapping.snap(floor, touch, tolerance, anchors = listOf(from))
        return commit(floor, WallEditing.add(floor, PlanWall(from, end.point))) { result ->
            copy(selected = result.walls.lastIndex, fixed = WallEnd.START, chainFrom = end.point.takeUnless {
                end.kind == SnapKind.CORNER || end.kind == SnapKind.WALL
            })
        }
    }

    fun stopDrawing(): WallSession = copy(chainFrom = null, notice = null)

    fun select(floor: PlanFloor, touch: PlanPoint, tolerance: Double): WallSession =
        select(WallEditing.wallAt(floor, touch, tolerance))

    fun select(index: Int?): WallSession =
        copy(selected = index, fixed = if (index == selected) fixed else WallEnd.START, chainFrom = null, notice = null)

    fun swapFixedEnd(): WallSession = copy(fixed = fixed.other)

    fun moveCorner(floor: PlanFloor, end: WallEnd, to: PlanPoint): WallStep = withSelected(floor) { index ->
        commit(floor, WallEditing.moveCorner(floor, index, end, to)) { copy(chainFrom = null) }
    }

    fun resize(floor: PlanFloor, meters: Double): WallStep = withSelected(floor) { index ->
        val free = floor.walls[index].at(fixed.other)
        commit(floor, WallEditing.setLength(floor, index, meters, fixed)) { result ->
            if (chainFrom == free) copy(chainFrom = result.walls[index].at(fixed.other)) else this
        }
    }

    fun deleteSelected(floor: PlanFloor): WallStep = withSelected(floor) { index ->
        commit(floor, WallEdit.Done(WallEditing.remove(floor, index))) { copy(selected = null, chainFrom = null) }
    }

    fun clear(floor: PlanFloor): WallStep =
        commit(floor, WallEdit.Done(floor.copy(walls = emptyList(), openings = emptyList()))) {
            copy(selected = null, chainFrom = null)
        }

    /** While drawing, undoing a wall goes back to where it started, so it can be drawn again. */
    fun undo(floor: PlanFloor): WallStep {
        val last = floor.walls.lastOrNull()
        val step = restore(floor, history.undo(floor.layout))
        val redraw = last != null && last.end == chainFrom && step.floor.walls == floor.walls.dropLast(1)
        return if (redraw) step.copy(session = step.session.copy(chainFrom = last?.start)) else step
    }

    fun redo(floor: PlanFloor): WallStep = restore(floor, history.redo(floor.layout))

    /** For edits made elsewhere, such as openings and recognized walls. A new plan image starts over. */
    fun record(before: PlanFloor, after: PlanFloor): WallSession = when {
        before.imageFile != after.imageFile -> WallSession()
        before.layout == after.layout -> this
        else -> copy(history = history.record(before.layout), selected = selected?.takeIf { it in after.walls.indices },
            chainFrom = null, notice = null)
    }

    private fun restore(floor: PlanFloor, step: EditHistory.Step<WallLayout>?): WallStep {
        if (step == null) return WallStep(this, floor)
        val restored = PlanRooms.keepNames(floor, floor.copy(walls = step.value.walls, openings = step.value.openings))
        // With the same walls the selection still points to the right one, ready for another try.
        val same = restored.walls.size == floor.walls.size
        return WallStep(WallSession(selected = selected.takeIf { same }, fixed = if (same) fixed else WallEnd.START,
            history = step.history), restored)
    }

    private fun withSelected(floor: PlanFloor, edit: (Int) -> WallStep): WallStep =
        selected?.takeIf { it in floor.walls.indices }?.let(edit) ?: WallStep(copy(selected = null), floor)

    private fun refuse(floor: PlanFloor, reason: WallRefusal) = WallStep(copy(notice = reason.message), floor)

    private fun commit(before: PlanFloor, edit: WallEdit, next: (PlanFloor) -> WallSession): WallStep = when (edit) {
        is WallEdit.Refused -> refuse(before, edit.reason)
        is WallEdit.Done -> WallStep(
            next(edit.floor).copy(notice = null, history =
                if (edit.floor.layout == before.layout) history else history.record(before.layout)),
            PlanRooms.keepNames(before, edit.floor)
        )
    }

    private val PlanFloor.layout: WallLayout get() = WallLayout(walls, openings)
}
