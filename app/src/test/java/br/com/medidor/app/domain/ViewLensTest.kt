package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewLensTest {
    private val width = 1080
    private val height = 1656

    @Test fun theLensOfTheCrosshairShowsTheMiddleOfTheView() {
        val lens = checkNotNull(ViewLens.aiming(width, height, AimZoom.CLOSE))
        assertEquals(540f, lens.x); assertEquals(828f, lens.y)
        assertEquals(lens.x, lens.sourceX); assertEquals(lens.y, lens.sourceY)
        assertEquals(lens.radius / 3, lens.reach, .01f)
    }

    @Test fun withoutZoomThereIsNoLens() {
        assertNull(ViewLens.aiming(width, height, AimZoom.OFF))
        assertNull(ViewLens.aiming(0, 0, AimZoom.CLOSE))
    }

    @Test fun theButtonGoesThroughEveryZoomAndBack() {
        val seen = generateSequence(AimZoom.CLOSE) { it.next() }.take(AimZoom.entries.size + 1).toList()
        assertEquals(AimZoom.entries.toSet(), seen.toSet())
        assertEquals(seen.first(), seen.last())
    }

    @Test fun theLensStaysOnTheViewAndNeverUnderTheFinger() {
        for (x in 0..width step 40) for (y in 0..height step 36) {
            val lens = ViewLens.dragging(x.toFloat(), y.toFloat(), width, height)
            assertNotNull(lens); checkNotNull(lens)
            assertTrue(lens.x - lens.radius >= -.01f && lens.x + lens.radius <= width + .01f)
            assertTrue(lens.y - lens.radius >= -.01f && lens.y + lens.radius <= height + .01f)
            assertFalse("covered at $x, $y", lens.covers(x.toFloat(), y.toFloat()))
            assertEquals(x.toFloat(), lens.sourceX); assertEquals(y.toFloat(), lens.sourceY)
        }
    }

    @Test fun aFingerOutsideTheViewHasNoLens() {
        assertNull(ViewLens.dragging(-1f, 20f, width, height))
        assertNull(ViewLens.dragging(20f, height + 1f, width, height))
    }
}
