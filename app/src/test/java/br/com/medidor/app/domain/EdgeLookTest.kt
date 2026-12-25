package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EdgeLookTest {
    private fun line(y: Int, from: Int = 60, to: Int = 580) = ImageEdge(from.toDouble(), y.toDouble(), to.toDouble(), y.toDouble(), 1.0)

    /** Boards of a shelf: each has its own brightness, so their edges are all different. */
    private fun shelf(down: Int): (Int, Int) -> Int = { _, y -> listOf(200, 60, 150, 90, 230)[((y - down).coerceIn(0, 399)) / 80] }
    /** Joints of a floor, all alike. */
    private fun floor(down: Int): (Int, Int) -> Int = { _, y -> if (Math.floorMod(y - down, 40) < 4) 90 else 200 }

    private fun find(before: (Int, Int) -> Int, after: (Int, Int) -> Int, y: Int, reach: Double) =
        EdgeLook.of(line(y), 640, 480, before).find(line(y), 640, 480, reach, after)

    @Test fun anEdgeIsFoundWhereItMoved() {
        // The place grows to the side of ImageEdge.aside, which is up for a line that goes to the right.
        val shift = checkNotNull(find(shelf(0), shelf(14), 160, 30.0))
        assertEquals(-14.0, shift.at(.5), 1.0)
        assertEquals(shift.a, shift.b, 1.0)
    }

    @Test fun edgesThatLookTheSameAreNotMistaken() {
        assertNull(find(floor(0), floor(20), 160, 50.0))
        // With less doubt about the place there is only one.
        assertEquals(-8.0, checkNotNull(find(floor(0), floor(8), 160, 18.0)).at(.5), 1.0)
    }

    @Test fun anEdgeThatIsGoneIsNotFound() {
        assertNull(find(shelf(0), { _, _ -> 150 }, 160, 20.0))
    }

    @Test fun whatIsInFrontHidesAPart() {
        val look = EdgeLook.of(line(160), 640, 480, shelf(0))
        val covered = { x: Int, y: Int -> if (x in 60 until 260) 120 else shelf(0)(x, y) }
        val seen = checkNotNull(look.visible(line(160), 640, 480, covered))
        assertEquals(200.0 / 520, seen.start, .03)
        assertEquals(1.0, seen.endInclusive, .01)
        assertNull(look.visible(line(160), 640, 480) { _, _ -> 120 })
    }

    @Test fun theOtherWayAroundItIsTheSame() {
        val back = ImageEdge(580.0, 160.0, 60.0, 160.0, 1.0)
        assertNotNull(EdgeLook.of(line(160), 640, 480, shelf(0)).reversed().visible(back, 640, 480, shelf(0)))
        assertEquals(14.0, checkNotNull(EdgeLook.of(line(160), 640, 480, shelf(0)).reversed().find(back, 640, 480, 30.0, shelf(14))).at(.5), 1.0)
    }
}
