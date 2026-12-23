package br.com.medidor.app.domain

import br.com.medidor.app.domain.PieceShapes.box
import br.com.medidor.app.domain.PieceShapes.disc
import br.com.medidor.app.domain.PieceShapes.loose
import br.com.medidor.app.domain.PieceShapes.or
import br.com.medidor.app.domain.PieceShapes.shape
import org.junit.Assert.assertEquals
import org.junit.Test

class PieceSelectionTest {
    private val cells = PieceShapes.WIDTH * PieceShapes.HEIGHT

    private fun pieces(seen: List<PieceShape>, contrast: List<PieceShape> = emptyList(), wanted: (PieceShape) -> Boolean = { false }) =
        PieceSelection.pieces(seen, contrast, cells, wanted).toSet()

    @Test fun aGroupIsCountedAsItsPieces() {
        val cookies = listOf(disc(40, 40, 15), disc(70, 40, 15), disc(40, 70, 15), disc(70, 70, 15))
        val group = cookies.reduce { all, one -> all or one }
        val each = cookies.map { shape(inside = it) }
        assertEquals(each.toSet(), pieces(each + shape(inside = group)))
    }

    @Test fun thePartsOfAnObjectAreNotPieces() {
        val cookies = listOf(disc(40, 40, 20), disc(100, 40, 20), disc(40, 100, 20)).map { shape(inside = it) }
        val chips = listOf(disc(34, 36, 4), disc(46, 42, 4), disc(98, 36, 4), disc(40, 104, 4)).map { shape(inside = it) }
        assertEquals(cookies.toSet(), pieces(cookies + chips))
    }

    @Test fun twoPiecesThatTouchAreTwo() {
        val left = disc(50, 50, 18)
        val right = disc(86, 50, 18)
        val found = pieces(listOf(shape(inside = left), shape(inside = right), shape(quality = .99, inside = left or right)))
        assertEquals(setOf(50.5, 86.5), found.map { it.outline.center().x }.toSet())
    }

    @Test fun thePieceTheModelMissedInAPairIsFound() {
        val found = pieces(listOf(shape(inside = disc(50, 50, 18)), shape(inside = disc(50, 50, 18) or disc(86, 50, 18))))
        assertEquals(2, found.size)
    }

    @Test fun thePieceTheModelMissedInAGroupIsFound() {
        val coins = listOf(disc(50, 50, 18), disc(86, 50, 18), disc(68, 81, 18))
        val found = pieces(coins.take(2).map { shape(inside = it) } + shape(inside = coins.reduce { all, one -> all or one }))
        assertEquals(3, found.size)
    }

    @Test fun penWithACapIsOnePiece() {
        val pens = listOf(20, 50, 80).map { shape(inside = box(it, 20, 10, 120)) }
        val halves = listOf(20, 50, 80).flatMap { listOf(shape(inside = box(it, 20, 10, 58)), shape(inside = box(it, 80, 10, 60))) }
        assertEquals(pens.toSet(), pieces(pens + halves))
    }

    @Test fun piecesCutByTheBorderDoNotCount() {
        val whole = shape(inside = disc(60, 60, 20))
        assertEquals(setOf(whole), pieces(listOf(whole, shape(inside = box(0, 100, 30, 40)))))
    }

    @Test fun theTableIsNotAPiece() {
        val piece = shape(inside = disc(60, 60, 20))
        assertEquals(setOf(piece), pieces(listOf(piece, shape(inside = box(5, 5, 180, 200)))))
    }

    @Test fun contrastCompletesWhatTheModelMissed() {
        val seen = shape(inside = disc(60, 60, 15))
        val missed = loose(disc(120, 60, 15))
        assertEquals(setOf(seen, missed), pieces(listOf(seen), listOf(loose(disc(60, 60, 16)), missed)))
    }

    @Test fun somethingUnlikeManyPiecesIsNotCountedUnlessItIsWanted() {
        val screws = List(6) { shape(inside = box(20 + 25 * it, 30, 8, 40)) }
        val stain = shape(inside = disc(90, 150, 9))
        assertEquals(screws.toSet(), pieces(screws + stain))
        assertEquals((screws + stain).toSet(), pieces(screws + stain) { it === stain })
        // It stands out from the table by itself, so it is not a mark of the table.
        assertEquals((screws + stain).toSet(), pieces(screws + stain, listOf(loose(disc(90, 150, 9)))))
    }

    @Test fun theSameShapeSeenTwiceIsOne() {
        val better = shape(quality = .97, inside = disc(60, 60, 20))
        assertEquals(listOf(better), PieceSelection.distinct(listOf(shape(quality = .9, inside = disc(61, 60, 20)), better)))
    }
}
