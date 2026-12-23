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

    private fun box(x: Double, y: Double, width: Double, height: Double, tone: Int = 200, filled: Double = 1.0, contrast: Double = 120.0) = Piece(
        listOf(PlanPixel(x, y), PlanPixel(x + width, y), PlanPixel(x + width, y + height), PlanPixel(x, y + height)),
        (width * height * filled).toInt(), tone, tone, tone, contrast)

    private fun disc(x: Double, y: Double, radius: Double) = Piece(
        List(24) { PlanPixel(x + radius * cos(it * PI / 12), y + radius * sin(it * PI / 12)) },
        (PI * radius * radius).toInt(), 200, 200, 200, 120.0)

    private val clips = listOf(box(20.0, 20.0, 60.0, 20.0, filled = .4), box(120.0, 20.0, 55.0, 19.0, filled = .45), box(20.0, 90.0, 20.0, 62.0, filled = .38))

    @Test fun everythingCountsUntilAPieceIsChosen() {
        assertEquals(4, counting.update(clips + disc(200.0, 200.0, 15.0)).size)
        assertFalse(counting.filtering)
    }

    @Test fun onlyPiecesLikeTheChosenOneCount() {
        val coin = disc(200.0, 200.0, 15.0)
        val dirt = box(100.0, 100.0, 12.0, 4.0, tone = 150, filled = .5, contrast = 45.0)
        val dark = box(100.0, 150.0, 60.0, 20.0, tone = 20, filled = .4)
        val all = clips + coin + dirt + dark
        counting.update(all)
        assertTrue(counting.choose(PlanPixel(50.0, 30.0), 5.0))
        assertEquals(clips.map { it.center }.toSet(), counting.update(all).map { it.center }.toSet())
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
        assertEquals(3, counting.update(PieceFinder.find(pixels, width, 80)).size)
        assertTrue(counting.choose(PlanPixel(18.0, 20.0), 2.0))
        assertEquals(2, counting.update(PieceFinder.find(pixels, width, 80, counting.sensitivity(45))).size)
        assertFalse(counting.choose(PlanPixel(50.0, 30.0), 2.0))
    }

    @Test fun aSmallerPieceOfTheSameShapeIsAnotherKind() {
        val all = listOf(disc(40.0, 40.0, 20.0), disc(120.0, 40.0, 19.0), disc(200.0, 40.0, 11.0))
        counting.update(all)
        assertTrue(counting.choose(PlanPixel(40.0, 40.0), 5.0))
        assertEquals(2, counting.update(all).size)
    }

    @Test fun theChoiceSurvivesTheCameraMovingCloser() {
        counting.update(clips)
        counting.choose(PlanPixel(50.0, 30.0), 5.0)
        var scale = 1.0
        repeat(12) {
            scale *= 1.12
            val closer = clips.map { clip -> Piece(clip.outline.map { it * scale }, (clip.pixels * scale * scale).toInt(), clip.red, clip.green, clip.blue, clip.contrast) }
            assertEquals(3, counting.update(closer).size)
        }
    }

    @Test fun aFingerCloseToAPieceIsEnough() {
        counting.update(clips)
        assertTrue(counting.choose(PlanPixel(50.0, 44.0), 5.0))
        assertFalse(counting.choose(PlanPixel(50.0, 60.0), 5.0))
    }

    @Test fun twoPartsOfTheSameObjectCountOnce() {
        val left = box(20.0, 20.0, 18.0, 40.0)
        val right = box(42.0, 20.0, 18.0, 40.0)
        counting.update(listOf(left, right))
        val whole = box(20.0, 20.0, 40.0, 40.0).outline
        counting.waiting.forEach { counting.learn(it, PieceLook.PartOf(whole)) }
        // The camera moved a little since the closer look.
        val by = PlanPixel(6.0, 3.0)
        val counted = counting.update(listOf(left, right).map { piece -> piece.within(piece.outline.map { it + by }) }).single()
        assertEquals(1600.0, counted.area, 1.0)
        assertEquals(PlanPixel(46.0, 43.0), counted.center)
        assertEquals(0, counting.waiting.size)
    }

    @Test fun aPieceIsLookedAtOnlyOnce() {
        counting.update(clips)
        assertEquals(3, counting.waiting.size)
        counting.learn(counting.waiting.first(), PieceLook.Confirmed)
        counting.update(clips)
        assertEquals(2, counting.waiting.size)
    }

    @Test fun faintPiecesCountOnlyAfterACloserLook() {
        counting.chooseFaint(clips[0])
        assertEquals(0, counting.update(clips).size)
        counting.learn(counting.waiting.first { it.piece === clips[1] }, PieceLook.Confirmed)
        counting.learn(counting.waiting.first { it.piece === clips[2] }, PieceLook.Unsure)
        assertEquals(1, counting.update(clips).size)
        counting.reset()
        assertFalse(counting.faint)
        assertEquals(3, counting.update(clips).size)
    }
}
