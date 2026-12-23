package br.com.medidor.app.domain

import br.com.medidor.app.domain.PieceShapes.answer
import br.com.medidor.app.domain.PieceShapes.box
import br.com.medidor.app.domain.PieceShapes.disc
import br.com.medidor.app.domain.PieceShapes.or
import br.com.medidor.app.domain.PieceShapes.shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceShapeTest {
    @Test fun aRingIsTakenWithItsHole() {
        val ring = shape { x, y -> disc(60, 60, 20)(x, y) && !disc(60, 60, 10)(x, y) }
        assertEquals(shape(inside = disc(60, 60, 20)).area, ring.area)
        assertTrue(60 to 60 in ring)
        assertTrue(ring.solidity > .9)
    }

    @Test fun anUncertainAnswerIsNotAShape() {
        assertNull(PieceShape.of(answer(quality = .6, inside = disc(60, 60, 20)), 60 to 60))
        // The answer fades slowly from the center: there is no edge.
        val faded = PieceAnswer(100, 100, FloatArray(10000) { 3f - .08f * (kotlin.math.abs(it % 100 - 50) + kotlin.math.abs(it / 100 - 50)) }, .95)
        assertNull(PieceShape.of(faded, 50 to 50))
    }

    @Test fun onlyThePartUnderTheQuestionCounts() {
        val two = disc(50, 50, 20) or disc(120, 50, 6)
        assertEquals(shape(inside = disc(50, 50, 20)).area, PieceShape.of(answer(inside = two), 50 to 50)?.area)
        assertNull("Duas coisas do mesmo tamanho", PieceShape.of(answer(inside = disc(50, 50, 20) or disc(120, 50, 20)), 50 to 50))
    }

    @Test fun aShapeAtTheBorderIsCut() {
        assertTrue(shape(inside = box(0, 40, 30, 30)).cut)
        assertFalse(shape(inside = box(1, 40, 30, 30)).cut)
        // The border of the picture may be before the one of the answer.
        assertTrue(checkNotNull(PieceShape.of(answer(inside = box(70, 40, 60, 30)), 80 to 50, usedWidth = 100)).cut)
    }

    @Test fun theRestOfAPairIsTheOtherPiece() {
        val pair = shape(inside = box(20, 20, 20, 40) or box(40, 20, 20, 40))
        val rest = pair.without(listOf(shape(inside = box(20, 20, 20, 40))))
        assertEquals(800, rest?.area)
        assertNull("Só sobra uma beirada", shape(inside = disc(60, 60, 20)).without(listOf(shape(inside = disc(61, 60, 18)))))
    }

    @Test fun whatIsBetweenPiecesIsSurrounded() {
        val between = shape(inside = box(40, 40, 10, 10))
        val around = listOf(box(20, 30, 20, 30), box(50, 30, 20, 30), box(40, 30, 10, 10), box(40, 50, 10, 10)).map { shape(inside = it) }
        assertEquals(1.0, between.surroundedBy(around), .01)
        assertEquals(0.0, between.surroundedBy(listOf(shape(inside = box(100, 100, 20, 20)))), .01)
    }

    @Test fun aTinyOutlineIsNotEnough() {
        val outline = shape(inside = disc(60, 60, 20)).outline
        assertNotNull(PieceShape.of(outline, 192, 256, .8))
        assertNull(PieceShape.of(outline.map { it * .05 }, 192, 256, .8))
    }
}
