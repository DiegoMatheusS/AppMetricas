package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallSessionTest {
    private val empty = PlanFloor("Teste", imageFile = "a.jpg", imageWidth = 1000, imageHeight = 1000, knownMeters = 10.0,
        referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f))

    private fun at(x: Int, y: Int) = PlanPoint(x / 1000f, y / 1000f)

    /** Runs the taps like the screen does: the floor is saved, then the session moves on. */
    private fun taps(vararg points: PlanPoint, from: WallStep = WallStep(WallSession(), empty)) =
        points.fold(from) { step, point -> step.session.draw(step.floor, point, 20.0) }

    @Test fun fiveRoughTapsCloseARectangularRoom() {
        val room = taps(at(100, 100), at(605, 112), at(590, 492), at(108, 505), at(93, 108))
        assertEquals(4, room.floor.walls.size)
        assertNull("O canto inicial encerra o desenho", room.session.chainFrom)
        val (top, right, bottom, left) = room.floor.walls
        assertEquals("Reta", top.start.y, top.end.y, .0005f)
        assertEquals("Reta", right.start.x, right.end.x, .0005f)
        assertEquals("Reta", bottom.start.y, bottom.end.y, .0005f)
        assertEquals("Fecha no mesmo ponto", top.start, left.end)
        assertEquals("Esquadro", left.start.x, left.end.x, .0005f)
    }

    @Test fun tappingTheSamePlaceStopsWithoutAWall() {
        val stopped = taps(at(100, 100), at(105, 102))
        assertNull(stopped.session.chainFrom)
        assertTrue(stopped.floor.walls.isEmpty())
        assertFalse(stopped.session.history.canUndo)
    }

    @Test fun theNextWallContinuesFromATypedLength() {
        val drawn = taps(at(100, 100), at(600, 100))
        val sized = drawn.session.resize(drawn.floor, 4.2)
        assertEquals(sized.floor.walls[0].end, sized.session.chainFrom)
        val next = taps(at(520, 500), from = sized)
        assertEquals("A segunda parede sai da ponta corrigida", sized.floor.walls[0].end, next.floor.walls[1].start)
    }

    @Test fun everyEditCanBeUndoneAndRedone() {
        val drawn = taps(at(100, 100), at(600, 100), at(600, 500))
        val selected = drawn.session.select(drawn.floor, at(350, 108), 20.0)
        assertEquals(0, selected.selected)
        val deleted = selected.deleteSelected(drawn.floor)
        assertEquals(1, deleted.floor.walls.size)
        assertNull(deleted.session.selected)
        val undone = deleted.session.undo(deleted.floor)
        assertEquals(drawn.floor, undone.floor)
        assertEquals(deleted.floor, undone.session.redo(undone.floor).floor)
        val cleared = undone.session.clear(undone.floor)
        assertTrue(cleared.floor.walls.isEmpty())
        assertEquals(drawn.floor, cleared.session.undo(cleared.floor).floor)
    }

    @Test fun undoingWhileDrawingGoesBackToTheStartOfThatWall() {
        val drawn = taps(at(100, 100), at(600, 100), at(600, 500))
        val undone = drawn.session.undo(drawn.floor)
        assertEquals(drawn.floor.walls[1].start, undone.session.chainFrom)
        assertEquals(1, undone.floor.walls.size)
    }

    @Test fun undoingAnAdjustmentKeepsTheWallSelected() {
        val drawn = taps(at(100, 100), at(600, 100), at(600, 500))
        val sized = drawn.session.select(1).swapFixedEnd().resize(drawn.floor, 2.0)
        val undone = sized.session.undo(sized.floor)
        assertEquals(drawn.floor, undone.floor)
        assertEquals(1, undone.session.selected)
        assertEquals(WallEnd.END, undone.session.fixed)
    }

    @Test fun undoKeepsWhatIsNotAWall() {
        val drawn = taps(at(100, 100), at(600, 100))
        val taller = drawn.floor.copy(wallHeightMeters = 3.1)
        assertEquals(empty.copy(wallHeightMeters = 3.1), drawn.session.record(drawn.floor, taller).undo(taller).floor)
    }

    @Test fun aRefusedEditExplainsItselfAndChangesNothing() {
        val drawn = taps(at(100, 100), at(600, 100))
        val refused = drawn.session.resize(drawn.floor, 50.0)
        assertEquals(WallRefusal.OUTSIDE_PLAN.message, refused.session.notice)
        assertEquals(drawn.floor, refused.floor)
        assertEquals(drawn.session.history, refused.session.history)
        assertNull("O aviso some na próxima ação", refused.session.select(0).notice)
        assertNotNull(WallSession().draw(empty.copy(referenceEnd = null), at(1, 1), 20.0).session.notice)
    }

    @Test fun aNewPlanImageForgetsTheOldWalls() {
        val drawn = taps(at(100, 100), at(600, 100))
        assertEquals(WallSession(), drawn.session.record(drawn.floor, empty.copy(imageFile = "b.jpg")))
    }

    @Test fun aSelectionThatNoLongerExistsIsIgnored() {
        assertEquals(WallStep(WallSession(), empty), WallSession(selected = 3).deleteSelected(empty))
        assertEquals(WallStep(WallSession(), empty), WallSession(selected = 3).resize(empty, 2.0))
    }
}
