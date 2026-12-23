package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceCountingTest {
    private val counting = PieceCounting()
    private var search = 0

    private fun count(found: List<Piece>): List<Piece> {
        counting.update(found, ++search)
        return counting.counted()
    }

    private fun box(x: Double, y: Double, width: Double, height: Double, tone: Int = 200, filled: Double = 1.0, contrast: Double = 120.0) = Piece(
        listOf(PlanPixel(x, y), PlanPixel(x + width, y), PlanPixel(x + width, y + height), PlanPixel(x, y + height)),
        (width * height * filled).toInt(), tone, tone, tone, contrast)

    private fun disc(x: Double, y: Double, radius: Double) = Piece(
        List(24) { PlanPixel(x + radius * cos(it * PI / 12), y + radius * sin(it * PI / 12)) },
        (PI * radius * radius).toInt(), 200, 200, 200, 120.0)

    private val clips = listOf(box(20.0, 20.0, 60.0, 20.0, filled = .4), box(120.0, 20.0, 55.0, 19.0, filled = .45), box(20.0, 90.0, 20.0, 62.0, filled = .38))

    @Test fun everythingCountsUntilAPieceIsChosen() {
        assertEquals(4, count(clips + disc(200.0, 200.0, 15.0)).size)
        assertFalse(counting.filtering)
    }

    @Test fun onlyPiecesLikeTheChosenOneCount() {
        val coin = disc(200.0, 200.0, 15.0)
        val dirt = box(100.0, 100.0, 12.0, 4.0, tone = 150, filled = .5, contrast = 45.0)
        val dark = box(100.0, 150.0, 60.0, 20.0, tone = 20, filled = .4)
        val all = clips + coin + dirt + dark
        count(all)
        assertTrue(counting.choose(PlanPixel(50.0, 30.0), 5.0))
        assertEquals(clips.map { it.center }.toSet(), count(all).map { it.center }.toSet())
    }

    @Test fun touchingARedPieceOnAnUnevenTableCountsOnlyTheRedOnes() {
        val width = 100
        val pixels = IntArray(width * 80) { val gray = 50 + it % width * 2; -0x1000000 or (gray * 0x10101) }
        fun paint(left: Int, top: Int, color: Int) {
            for (y in top..top + 14) for (x in left..left + 14) pixels[y * width + x] = color
        }
        paint(12, 15, 0xFFEA2010.toInt())
        paint(66, 42, 0xFFDD2815.toInt())
        paint(20, 50, 0xFF1040EE.toInt())
        assertEquals(3, count(PieceFinder.find(pixels, width, 80)).size)
        assertTrue(counting.choose(PlanPixel(18.0, 20.0), 2.0))
        assertEquals(2, count(PieceFinder.find(pixels, width, 80, counting.sensitivity(45))).size)
        assertFalse(counting.choose(PlanPixel(50.0, 30.0), 2.0))
    }

    @Test fun aSmallerPieceOfTheSameShapeIsAnotherKind() {
        val all = listOf(disc(40.0, 40.0, 20.0), disc(120.0, 40.0, 19.0), disc(200.0, 40.0, 11.0))
        count(all)
        assertTrue(counting.choose(PlanPixel(40.0, 40.0), 5.0))
        assertEquals(2, count(all).size)
    }

    @Test fun theChoiceSurvivesTheCameraMovingCloser() {
        count(clips)
        counting.choose(PlanPixel(50.0, 30.0), 5.0)
        var scale = 1.0
        repeat(12) {
            scale *= 1.12
            val closer = clips.map { clip -> Piece(clip.outline.map { it * scale }, (clip.pixels * scale * scale).toInt(), clip.red, clip.green, clip.blue, clip.contrast) }
            assertEquals(3, count(closer).size)
        }
    }

    @Test fun aFingerCloseToAPieceIsEnough() {
        count(clips)
        assertTrue(counting.choose(PlanPixel(50.0, 44.0), 5.0))
        assertFalse(counting.choose(PlanPixel(50.0, 60.0), 5.0))
    }

    @Test fun aPieceTheModelFoundIsComparedWithoutContrast() {
        val found = clips.map { Piece(it.outline, it.pixels, it.red, it.green, it.blue, contrast = null) }
        count(found + disc(200.0, 200.0, 15.0))
        counting.choose(found[0])
        assertEquals(3, count(found + disc(200.0, 200.0, 15.0)).size)
        assertEquals("Sem contraste conhecido, vale a sensibilidade de sempre", 45, counting.sensitivity(45))
    }

    @Test fun piecesFollowTheCameraBetweenTwoSearches() {
        count(clips)
        val move = PlaneMove(1.0, 0.0, 30.0, 0.0, 1.0, -8.0)
        counting.move(move, 400, 400)
        assertEquals(clips.map { move.of(it.center) }.toSet(), counting.counted().map { it.center }.toSet())
        // Two of them leave the picture on the left.
        counting.move(PlaneMove(1.0, 0.0, -85.0, 0.0, 1.0, 0.0), 400, 400)
        assertEquals(1, counting.counted().size)
    }

    @Test fun aSearchInProgressDoesNotTakePiecesAway() {
        count(clips)
        counting.update(clips.take(1), ++search, complete = false)
        assertEquals(3, counting.counted().size)
        // The same search looked at everything and did not find the third one again.
        counting.update(clips.take(2), search, complete = true)
        assertEquals(2, counting.counted().size)
    }

    @Test fun aGroupSeenAtFirstDoesNotHideThePieces() {
        val pair = listOf(box(20.0, 20.0, 18.0, 40.0), box(42.0, 20.0, 18.0, 40.0))
        count(pair)
        val group = box(20.0, 20.0, 40.0, 40.0)
        counting.update(listOf(group), ++search, complete = false)
        assertEquals(pair, counting.counted())
        assertTrue(counting.unsettled)
        counting.update(listOf(group), search, complete = true)
        assertEquals(listOf(group), counting.counted())
        assertFalse(counting.unsettled)
    }

    @Test fun aSearchMayChangeItsMindAboutWhatItFound() {
        val whole = box(20.0, 20.0, 40.0, 40.0)
        counting.update(listOf(box(20.0, 20.0, 18.0, 40.0), box(42.0, 20.0, 18.0, 40.0)), 1, complete = false)
        counting.update(listOf(whole), 1, complete = false)
        assertEquals(listOf(whole), counting.counted())
    }

    @Test fun eachPieceKeepsItsNumber() {
        val numbers = count(clips).map { it.center }
        assertEquals(numbers, count(clips.reversed() + disc(10.0, 5.0, 4.0)).take(3).map { it.center })
    }

    @Test fun theChosenKindIsKeptWhenTheCameraGoesSomewhereElse() {
        count(clips)
        counting.choose(clips[0])
        counting.forget()
        assertEquals(0, counting.counted().size)
        assertEquals(3, count(clips + disc(200.0, 200.0, 15.0)).size)
        counting.reset()
        assertEquals(4, count(clips + disc(200.0, 200.0, 15.0)).size)
    }
}
