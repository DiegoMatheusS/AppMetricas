package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanNotesTest {
    private fun note(text: String) = PlanNotes.read(text).single()
    private fun door(width: Double? = null, height: Double? = null) = PlanNote.Opening(OpeningType.DOOR, width, height)
    private fun window(width: Double? = null, height: Double? = null, sill: Double? = null) = PlanNote.Opening(OpeningType.WINDOW, width, height, sill)

    @Test fun codesTellDoorsFromWindows() {
        listOf("P7", "(P7)", "(P7", "P 7", "P-12").forEach { assertEquals(it, door(), note(it)) }
        listOf("J4", "(J4)", "J4)").forEach { assertEquals(it, window(), note(it)) }
    }

    @Test fun sizesOfDoorsAndWindowsAreReadInAnyOfTheUsualWays() {
        assertEquals(door(.8, 2.1), note("P2 80x210cm"))
        assertEquals("Sem o espaço", door(.7, 2.1), note("P170×210cm"))
        assertEquals(door(.8, 2.1), note(".80x2.10"))
        assertEquals("Alta como uma porta", door(1.6, 2.1), note("160x210"))
        assertEquals(window(1.8, .6), note("J4 180x60cm"))
        assertEquals("O J fino se perde e sobra o número dele", window(1.5, 1.2), note("5150x120cm"))
        assertEquals("Com peitoril é janela", window(1.51, 1.21, 1.0), note("1.51x1.21/1.00"))
        assertEquals(window(2.0, 1.2, 1.1), note("2,00 x 1,20 / 1,10"))
    }

    @Test fun lengthsAreaAndPerimeterOfARoom() {
        assertEquals(PlanNote.Length(10.45), note("10,45"))
        assertEquals(PlanNote.Length(.9), note(".90"))
        assertEquals(PlanNote.Length(3.5), note("3.500"))
        assertEquals("Sem vírgula são centímetros", PlanNote.Length(2.78), note("278cm"))
        assertEquals(PlanNote.Area(14.93), note("A: 14,93m²"))
        assertEquals(PlanNote.Perimeter(15.56), note("P: 15,56m"))
    }

    @Test fun otherTextsSayNothingAboutSizes() {
        listOf("Cozinha", "Quarto 1", "1 de 1", "07", "2", "P", "PLANTA BAIXA", "15'-8\"x12'-2\"", "R$ 1.200,00").forEach {
            assertTrue(it, PlanNotes.read(it).isEmpty())
        }
    }
}
