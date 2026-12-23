package br.com.medidor.app.domain

import br.com.medidor.app.domain.PieceShapes.answer
import br.com.medidor.app.domain.PieceShapes.box
import br.com.medidor.app.domain.PieceShapes.disc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceSearchTest {
    private val width = 384
    private val height = 512
    private val discs = listOf(disc(40, 40, 16), disc(110, 60, 16), disc(60, 180, 16))
    private val stick = box(132, 120, 8, 90)
    private val table = answer { x, y -> (discs + stick).none { it(x, y) } }
    private var questions = 0

    /** Knows what is at each point, as the model would. */
    private fun ask(point: PlanPixel): List<PieceAnswer> {
        questions++
        val x = (point.x / PieceModelView.CELL).toInt()
        val y = (point.y / PieceModelView.CELL).toInt()
        val thing = (discs + stick).firstOrNull { it(x, y) }
        return listOf(if (thing == null) table else answer(inside = thing), table)
    }

    private fun search(first: PlanPixel? = null, sample: Piece? = null, loose: List<Piece> = emptyList()) =
        PieceSearch(IntArray(width * height) { 0xFF808080.toInt() }, width, height, loose, first, sample, ::ask)

    @Test fun everythingInThePictureIsFound() {
        val search = search()
        while (!search.done) search.advance(10)
        val found = search.pieces()
        assertEquals(4, found.size)
        // Two pixels of the picture for each cell of the answer.
        for ((x, y) in listOf(40 to 40, 110 to 60, 60 to 180, 136 to 165))
            assertTrue("$x $y", found.any { it.center.distanceTo(PlanPixel(x * 2.0, y * 2.0)) < 3 })
        assertEquals(128, found.first { it.length < 100 }.red)
    }

    @Test fun theFirstPassSkipsWhatIsKnown() {
        val search = search()
        while (!search.overviewDone) search.advance(1)
        assertTrue("$questions perguntas", questions < 60)
        assertFalse(search.done)
        while (!search.done) search.advance(50)
        assertEquals("Uma pergunta em cada lugar da grade", 12 * 16, questions)
    }

    @Test fun thePointThePersonTouchedComesFirst() {
        val search = search(first = PlanPixel(272.0, 330.0))
        search.advance(1)
        assertEquals(1, questions)
        assertEquals(136.0 * 2, checkNotNull(search.touchedPiece()).center.x, 2.0)
    }

    @Test fun touchingTheTableIsNotAPiece() {
        val search = search(first = PlanPixel(20.0, 480.0))
        search.advance(1)
        assertNull(search.touchedPiece())
    }

    @Test fun piecesFoundByContrastAreAskedAboutBeforeTheRest() {
        val loose = Piece(listOf(PlanPixel(90.0, 330.0), PlanPixel(150.0, 330.0), PlanPixel(150.0, 390.0), PlanPixel(90.0, 390.0)), 3600, 128, 128, 128, 90.0)
        val search = search(loose = listOf(loose))
        search.advance(1)
        assertEquals(1, search.pieces().size)
        assertEquals(0.0, search.pieces().single().center.distanceTo(PlanPixel(120.0, 360.0)), 3.0)
    }
}
