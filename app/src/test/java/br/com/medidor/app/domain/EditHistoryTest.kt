package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditHistoryTest {
    @Test fun undoAndRedoWalkThroughEveryEdit() {
        val edited = EditHistory<Int>().record(1).record(2)
        val first = edited.undo(3)!!
        assertEquals(2, first.value)
        val second = first.history.undo(first.value)!!
        assertEquals(1, second.value)
        assertFalse(second.history.canUndo)
        val again = second.history.redo(second.value)!!
        assertEquals(2, again.value)
        assertEquals(3, again.history.redo(again.value)!!.value)
    }

    @Test fun aNewEditDiscardsWhatWasUndone() {
        val undone = EditHistory<Int>().record(1).undo(2)!!
        assertTrue(undone.history.canRedo)
        assertFalse(undone.history.record(undone.value).canRedo)
    }

    @Test fun emptyHistoryHasNothingToUndoAndOldEditsAreForgotten() {
        assertNull(EditHistory<Int>().undo(1))
        assertNull(EditHistory<Int>().redo(1))
        var history = (0 until 80).fold(EditHistory<Int>()) { all, value -> all.record(value) }
        var current = 80
        var steps = 0
        while (true) { val step = history.undo(current) ?: break; history = step.history; current = step.value; steps++ }
        assertEquals(50, steps)
        assertEquals(30, current)
    }
}
