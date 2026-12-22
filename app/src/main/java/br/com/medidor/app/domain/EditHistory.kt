package br.com.medidor.app.domain

/** Undo and redo over immutable snapshots; a new edit discards what had been undone. */
data class EditHistory<T>(
    private val past: List<T> = emptyList(),
    private val future: List<T> = emptyList()
) {
    data class Step<T>(val value: T, val history: EditHistory<T>)

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    fun record(before: T): EditHistory<T> = EditHistory((past + before).takeLast(LIMIT))

    fun undo(current: T): Step<T>? =
        past.lastOrNull()?.let { Step(it, EditHistory(past.dropLast(1), future + current)) }

    fun redo(current: T): Step<T>? =
        future.lastOrNull()?.let { Step(it, EditHistory(past + current, future.dropLast(1))) }

    private companion object { const val LIMIT = 50 }
}
