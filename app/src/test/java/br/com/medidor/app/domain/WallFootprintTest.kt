package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class WallFootprintTest {
    /** Walls in meters on a square image of 20 m, with 100 pixels to the meter. */
    private fun footprint(walls: List<List<Double>>, vararg openings: PlanOpening) = WallFootprint(PlanFloor(
        "Térreo", imageWidth = 2000, imageHeight = 2000, knownMeters = 20.0, referenceStart = PlanPoint(0f, 0f),
        referenceEnd = PlanPoint(1f, 0f), openings = openings.toList(), walls = walls.map { (ax, ay, bx, by) ->
            PlanWall(PlanPoint((ax / 20).toFloat(), (ay / 20).toFloat()), PlanPoint((bx / 20).toFloat(), (by / 20).toFloat()))
        }), 100.0)

    private val room = listOf(listOf(5.0, 5.0, 9.0, 5.0), listOf(9.0, 5.0, 9.0, 8.0), listOf(9.0, 8.0, 5.0, 8.0), listOf(5.0, 8.0, 5.0, 5.0))

    private fun WallFootprint.outlineMeters() = outline().sumOf { it.vector.length }

    private fun WallFootprint.covers(point: PlanPixel) = pieces.any { shape ->
        val turns = shape.indices.map { (shape[(it + 1) % 4] - shape[it]).cross(point - shape[it]) }
        turns.all { it >= 0 } || turns.all { it <= 0 }
    }

    @Test fun aRoomHasOneOuterAndOneInnerRectangle() {
        val shape = footprint(room)
        assertEquals(2 * (4.14 + 3.14) + 2 * (3.86 + 2.86), shape.outlineMeters(), .001)
        assertEquals(8, shape.outline().size)
        assertEquals(4.14, shape.right - shape.left, 1e-4)
        assertEquals(3.14, shape.bottom - shape.top, 1e-4)
    }

    @Test fun aWallThatArrivesInTheMiddleOpensTheFaceOfTheOther() {
        val shape = footprint(room + listOf(listOf(7.0, 5.0, 7.0, 8.0)))
        // The inner rectangle becomes two, each 1.86 m wide.
        assertEquals(2 * (4.14 + 3.14) + 4 * (1.86 + 2.86), shape.outlineMeters(), .001)
    }

    @Test fun aWallDrawnInTwoPartsShowsNoSeam() {
        val whole = footprint(listOf(listOf(5.0, 5.0, 9.0, 5.0)))
        val parts = footprint(listOf(listOf(5.0, 5.0, 7.0, 5.0), listOf(7.0, 5.0, 9.0, 5.0)))
        assertEquals(2 * (4 + .14), whole.outlineMeters(), .001)
        assertEquals(whole.outlineMeters(), parts.outlineMeters(), .001)
    }

    @Test fun anOpeningClosesTheWallOnBothSides() {
        val shape = footprint(room, PlanOpening(0, OpeningType.DOOR, .5, 1.0, 0.0, 2.1))
        val closed = footprint(room).outlineMeters()
        assertEquals("Saem duas faces de 1 m e entram duas laterais de 14 cm", closed - 2 + .28, shape.outlineMeters(), .001)
        assertEquals(1.0, shape.openings.single().axis.vector.length, 1e-6)
        assertEquals(5, shape.pieces.size)
    }

    @Test fun slantedCornersEndWhereTheFacesCross() {
        for (degrees in listOf(50, 70, 90, 120, 160)) {
            val angle = Math.toRadians(degrees.toDouble())
            val shape = footprint(listOf(listOf(10.0, 10.0, 14.0, 10.0), listOf(10.0, 10.0, 10 + 4 * cos(angle), 10 + 4 * sin(angle))))
            // Both faces lose on the inside what they gain on the outside, so only the lengths and the two ends count.
            assertEquals("$degrees graus", 4 * 4 + 2 * .14, shape.outlineMeters(), .002)
            assertEquals("$degrees graus", 6, shape.outline().size)
        }
    }

    /** Whatever the walls, the outline is exactly the border between what is wall and what is not. */
    @Test fun outlineSeparatesWallFromAirInRandomPlans() {
        val random = Random(7)
        repeat(150) { plan ->
            val corners = List(6) { random.nextDouble(2.0, 18.0) to random.nextDouble(2.0, 18.0) }
            val walls = List(8) { corners.random(random) to corners.random(random) }.filter { (a, b) -> a != b }
                .map { (a, b) -> listOf(a.first, a.second, b.first, b.second) }
            val shape = footprint(walls)
            shape.outline().forEach { side ->
                val normal = side.vector.unit()!!.normal() * PROBE
                listOf(.2, .5, .8).filter { side.vector.length > .02 }.forEach { fraction ->
                    val point = side.at(fraction)
                    assertTrue("Planta $plan em $point", shape.covers(point + normal) != shape.covers(point - normal))
                }
            }
            // The other way around: crossing from wall to air always crosses the outline.
            shape.pieces.forEach { piece -> piece.indices.forEach { index ->
                val side = PixelSegment(piece[index], piece[(index + 1) % 4])
                val point = side.at(random.nextDouble(.1, .9))
                val normal = side.vector.unit()!!.normal() * PROBE
                if (shape.covers(point + normal) != shape.covers(point - normal))
                    assertTrue("Planta $plan sem contorno em $point", shape.outline().minOf { it.distanceTo(point) } < .003)
            } }
        }
    }

    @Test fun shortWallsAndOpeningsAtTheCornerKeepASimpleShape() {
        val shape = footprint(listOf(listOf(5.0, 5.0, 5.1, 5.0), listOf(5.1, 5.0, 5.1, 8.0), listOf(5.0, 5.0, 5.0, 9.0)))
        assertTrue(shape.pieces.all { it.size == 4 })
        val door = footprint(room, PlanOpening(0, OpeningType.DOOR, .125, 1.0, 0.0, 2.1))
        assertEquals(0.0, abs(door.openings.single().axis.start.x - 5.0), 1e-4)
        assertTrue(door.outlineMeters() > 0)
    }

    private companion object {
        /** How far to look on each side of a line: close, because faces that cross at a narrow angle leave thin wedges. */
        const val PROBE = .0002
    }
}
