package br.com.medidor.app.domain

/** Walls drawn one after the other: where the next one starts and how many this sequence already has. */
data class WallChain(val from: PlanPoint, val walls: Int = 0)

/** Everything an undo brings back: what was drawn and what the person was doing with it. */
data class WallSnapshot(
    val walls: List<PlanWall>, val openings: List<PlanOpening>,
    val selected: Int?, val fixed: WallEnd, val chain: WallChain?
)

/** [floor] is what has to be saved; [session] only becomes current after that succeeds. */
data class WallStep(val session: WallSession, val floor: PlanFloor)

/** What the person is doing with the walls of one floor, separate from the saved project. */
data class WallSession(
    val selected: Int? = null,
    /** End of the selected wall that stays in place when its length is typed. */
    val fixed: WallEnd = WallEnd.START,
    /** Set while walls are being drawn. */
    val chain: WallChain? = null,
    val notice: String? = null,
    private val history: EditHistory<WallSnapshot> = EditHistory()
) {
    /** The first point of a sequence is not a wall yet, but it can also be taken back. */
    private val onlyStarted get() = chain?.walls == 0
    val canUndo: Boolean get() = onlyStarted || history.canUndo
    val canRedo: Boolean get() = history.canRedo

    /** First tap starts a wall and each following tap ends one. Reaching an existing wall ends the sequence. */
    fun draw(floor: PlanFloor, touch: PlanPoint, tolerance: Double): WallStep {
        if (!floor.calibrated) return refuse(floor, WallRefusal.NO_SCALE)
        val (from, drawn) = chain
            ?: return WallStep(copy(chain = WallChain(WallSnapping.snap(floor, touch, tolerance).point),
                selected = null, notice = null), floor)
        if (floor.pixel(from).distanceTo(floor.pixel(touch)) <= tolerance) return WallStep(stopDrawing(), floor)
        val end = WallSnapping.snap(floor, touch, tolerance, anchors = listOf(from))
        return commit(floor, WallEditing.add(floor, PlanWall(from, end.point))) { result ->
            copy(selected = result.walls.lastIndex, fixed = WallEnd.START, chain = WallChain(end.point, drawn + 1).takeUnless {
                end.kind == SnapKind.CORNER || end.kind == SnapKind.WALL
            })
        }
    }

    fun stopDrawing(): WallSession = copy(chain = null, notice = null)

    fun select(floor: PlanFloor, touch: PlanPoint, tolerance: Double): WallSession =
        select(WallEditing.wallAt(floor, touch, tolerance))

    fun select(index: Int?): WallSession =
        copy(selected = index, fixed = if (index == selected) fixed else WallEnd.START, chain = null, notice = null)

    fun swapFixedEnd(): WallSession = copy(fixed = fixed.other)

    fun moveCorner(floor: PlanFloor, end: WallEnd, to: PlanPoint): WallStep = withSelected(floor) { index ->
        commit(floor, WallEditing.moveCorner(floor, index, end, to)) { copy(chain = null) }
    }

    fun resize(floor: PlanFloor, meters: Double): WallStep = withSelected(floor) { index ->
        val free = floor.walls[index].at(fixed.other)
        commit(floor, WallEditing.setLength(floor, index, meters, fixed)) { result ->
            if (chain?.from == free) copy(chain = chain.copy(from = result.walls[index].at(fixed.other))) else this
        }
    }

    fun deleteSelected(floor: PlanFloor): WallStep = withSelected(floor) { index ->
        commit(floor, WallEdit.Done(WallEditing.remove(floor, index))) { copy(selected = null, chain = null) }
    }

    fun clear(floor: PlanFloor): WallStep =
        commit(floor, WallEdit.Done(floor.copy(walls = emptyList(), openings = emptyList()))) {
            copy(selected = null, chain = null)
        }

    /**
     * Takes back one touch: a wall goes away and its start waits for another end, and a start alone
     * goes away too. Walls of an earlier sequence stay until this one is gone.
     */
    fun undo(floor: PlanFloor): WallStep =
        if (onlyStarted) WallStep(stopDrawing(), floor) else restore(floor, history.undo(snapshot(floor)))

    fun redo(floor: PlanFloor): WallStep = restore(floor, history.redo(snapshot(floor)))

    /** For edits made elsewhere, such as openings and recognized walls. A new plan image starts over. */
    fun record(before: PlanFloor, after: PlanFloor): WallSession = when {
        before.imageFile != after.imageFile -> WallSession()
        sameDrawing(before, after) -> this
        else -> copy(history = history.record(snapshot(before)), selected = selected?.takeIf { it in after.walls.indices },
            chain = null, notice = null)
    }

    private fun restore(floor: PlanFloor, step: EditHistory.Step<WallSnapshot>?): WallStep {
        val (then, history) = step ?: return WallStep(this, floor)
        return WallStep(WallSession(then.selected, then.fixed, then.chain, history = history),
            PlanRooms.keepNames(floor, floor.copy(walls = then.walls, openings = then.openings)))
    }

    private fun withSelected(floor: PlanFloor, edit: (Int) -> WallStep): WallStep =
        selected?.takeIf { it in floor.walls.indices }?.let(edit) ?: WallStep(copy(selected = null), floor)

    private fun refuse(floor: PlanFloor, reason: WallRefusal) = WallStep(copy(notice = reason.message), floor)

    private fun commit(before: PlanFloor, edit: WallEdit, next: (PlanFloor) -> WallSession): WallStep = when (edit) {
        is WallEdit.Refused -> refuse(before, edit.reason)
        is WallEdit.Done -> WallStep(
            next(edit.floor).copy(notice = null, history =
                if (sameDrawing(before, edit.floor)) history else history.record(snapshot(before))),
            PlanRooms.keepNames(before, edit.floor)
        )
    }

    private fun snapshot(floor: PlanFloor) = WallSnapshot(floor.walls, floor.openings, selected, fixed, chain)

    private fun sameDrawing(one: PlanFloor, other: PlanFloor) = one.walls == other.walls && one.openings == other.openings
}
