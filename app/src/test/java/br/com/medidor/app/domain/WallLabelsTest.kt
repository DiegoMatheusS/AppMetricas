package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WallLabelsTest {
    private fun label(ax: Double, ay: Double, bx: Double, by: Double, first: Boolean = false) =
        WallLabels.Label(PlanPixel(ax, ay), PlanPixel(bx, by), width = 40.0, height = 12.0, first = first)

    @Test fun aLengthIsWrittenOverTheMiddleOfItsWallAndNeverUpsideDown() {
        val (right, left, up, down) = WallLabels.place(listOf(label(0.0, 100.0, 200.0, 100.0), label(200.0, 300.0, 0.0, 300.0),
            label(400.0, 300.0, 400.0, 100.0), label(600.0, 100.0, 600.0, 300.0)), gap = 4.0)
        assertEquals(PlanPixel(100.0, 90.0), right!!.center)
        assertEquals("Mesmo desenhada ao contrário", 290.0, left!!.center.y, .01)
        assertEquals(0.0, abs(left.degrees), .01)
        listOf(up!! to 400, down!! to 600).forEach { (place, x) ->
            assertEquals("Lida de baixo para cima", -90.0, place.degrees, .01)
            assertEquals("à esquerda da parede", x - 10.0, place.center.x, .01)
        }
    }

    @Test fun aTextInTheWayGoesToTheOtherSideOrAlongTheWall() {
        // A double wall: the text of the second one would be over the text of the first.
        val (outer, inner) = WallLabels.place(listOf(label(0.0, 100.0, 200.0, 100.0), label(0.0, 105.0, 190.0, 105.0)), gap = 4.0)
        assertEquals(90.0, outer!!.center.y, .01)
        assertEquals("Do outro lado", 115.0, inner!!.center.y, .01)
        val third = WallLabels.place(listOf(label(0.0, 100.0, 200.0, 100.0), label(0.0, 105.0, 190.0, 105.0),
            label(0.0, 103.0, 180.0, 103.0)), gap = 4.0)[2]
        assertTrue("Ainda ao lado da própria parede: ${third?.center}", third!!.center.x in 20.0..160.0 && abs(third.center.x - 90) > 20)
    }

    @Test fun withoutAFreePlaceOnlyTheWallBeingEditedIsWritten() {
        val short = listOf(label(0.0, 100.0, 30.0, 100.0), label(0.0, 102.0, 29.0, 102.0), label(0.0, 101.0, 28.0, 101.0))
        val places = WallLabels.place(short, gap = 4.0)
        assertNotNull(places[0])
        assertNotNull(places[1])
        assertNull("Aparece ao ampliar", places[2])
        val edited = WallLabels.place(short.dropLast(1) + label(0.0, 101.0, 28.0, 101.0, first = true), gap = 4.0)
        assertNotNull(edited[2])
        assertEquals("e escolhe primeiro", 91.0, edited[2]!!.center.y, .01)
    }

    @Test fun aWallWithoutLengthDoesNotBreakTheOthers() {
        val places = WallLabels.place(listOf(label(5.0, 5.0, 5.0, 5.0), label(0.0, 100.0, 200.0, 100.0)), gap = 4.0)
        assertNotNull(places[1])
        assertTrue(places[0]!!.center.x.isFinite())
    }
}
