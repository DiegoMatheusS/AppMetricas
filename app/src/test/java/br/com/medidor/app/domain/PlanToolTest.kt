package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlanToolTest {
    private val empty = PlanFloor("Térreo")
    private val scanned = empty.copy(imageFile = "a.jpg", imageWidth = 1000, imageHeight = 1000)
    private val scaled = scanned.copy(referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f))
    private val drawn = scaled.copy(walls = listOf(PlanWall(PlanPoint(.1f, .1f), PlanPoint(.9f, .1f))))

    @Test fun theEditorStartsAtTheNextStep() {
        assertEquals(PlanTool.PLAN, PlanTool.starting(empty))
        assertEquals(PlanTool.SCALE, PlanTool.starting(scanned))
        assertEquals(PlanTool.DRAW, PlanTool.starting(scaled))
        assertEquals("Um toque distraído não pode mudar a escala", PlanTool.ADJUST, PlanTool.starting(drawn))
    }

    @Test fun aToolThatCannotWorkYetOpensTheMissingStepAndSaysWhy() {
        fun redirected(target: PlanTool, floor: PlanFloor, expected: PlanTool) {
            val choice = PlanTool.open(target, floor)
            assertEquals(expected, choice.tool)
            assertNotNull("$target sem explicação", choice.reason)
        }
        redirected(PlanTool.DRAW, empty, PlanTool.PLAN)
        redirected(PlanTool.SCALE, empty, PlanTool.PLAN)
        redirected(PlanTool.DRAW, scanned, PlanTool.SCALE)
        redirected(PlanTool.RECOGNIZE, scanned, PlanTool.SCALE)
        redirected(PlanTool.ADJUST, scaled, PlanTool.DRAW)
        redirected(PlanTool.OPENINGS, scaled, PlanTool.DRAW)
        redirected(PlanTool.ROOMS, scaled, PlanTool.DRAW)
        redirected(PlanTool.MODEL, scaled, PlanTool.DRAW)
    }

    @Test fun everyToolOpensWhenItsStepsAreDone() {
        PlanTool.entries.forEach { assertEquals(PlanTool.Choice(it), PlanTool.open(it, drawn)) }
        listOf(PlanTool.PLAN, PlanTool.FLOORS, PlanTool.PROJECT).forEach { assertNull(PlanTool.open(it, empty).reason) }
        assertEquals("A maquete não depende da imagem", PlanTool.MODEL, PlanTool.open(PlanTool.MODEL, drawn.copy(imageFile = null)).tool)
    }
}
