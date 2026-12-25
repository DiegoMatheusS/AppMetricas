package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeDisplayTest {
    private val width = 1000
    private val height = 2000
    private fun line(id: Int, ax: Number, ay: Number, bx: Number, by: Number) = EdgeDisplay.Line(id, ax.toFloat(), ay.toFloat(), bx.toFloat(), by.toFloat())

    @Test fun onlyThePartInsideTheViewIsDrawn() {
        val inside = checkNotNull(EdgeDisplay.inside(line(1, -500, 100, 500, 100), width, height))
        assertEquals(0f, inside.ax, .01f)
        assertEquals(500f, inside.bx, .01f)
        assertNull(EdgeDisplay.inside(line(1, -500, 100, -10, 900), width, height))
        assertNull(EdgeDisplay.inside(line(1, 1200, 0, 1200, 900), width, height))
    }

    @Test fun theLongestLinesComeFirstAndCrumbsAreLeftOut() {
        val lines = listOf(line(1, 0, 0, 300, 0), line(2, 0, 50, 800, 50), line(3, 0, 90, 30, 90))
        assertEquals(listOf(2, 1), EdgeDisplay.worth(lines, width, height).map { it.id })
        val many = List(200) { line(it, 0, it * 5, 300 + it, it * 5) }
        assertTrue(EdgeDisplay.worth(many, width, height).size < 60)
    }

    @Test fun aShortLineHasNoRoomForAValue() {
        assertTrue(EdgeDisplay.labelled(line(1, 0, 0, 150, 0), width, height))
        assertFalse(EdgeDisplay.labelled(line(1, 0, 0, 60, 0), width, height))
    }

    @Test fun theAimStaysOnItsEdgeUntilAnotherIsClearlyCloser() {
        val first = line(1, 100, 1030, 900, 1030)
        assertEquals(1, EdgeDisplay.aimed(listOf(first, line(2, 100, 1060, 900, 1060)), width, height, null))
        assertEquals(1, EdgeDisplay.aimed(listOf(first, line(2, 100, 980, 900, 980)), width, height, 1))
        assertEquals(2, EdgeDisplay.aimed(listOf(line(1, 100, 1090, 900, 1090), line(2, 100, 1000, 900, 1000)), width, height, 1))
        assertNull(EdgeDisplay.aimed(listOf(line(1, 100, 1300, 900, 1300)), width, height, 1))
    }
}
