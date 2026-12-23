package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A room of 9 x 4 m at 50 pixels per meter, with walls of 20 cm that are painted between their openings. */
class PaintedWallsTest {
    private val width = 600
    private val height = 400
    private fun line(x1: Int, y1: Int, x2: Int, y2: Int) = PixelSegment(PlanPixel(x1.toDouble(), y1.toDouble()), PlanPixel(x2.toDouble(), y2.toDouble()))
    private val room = listOf(line(50, 100, 500, 100), line(50, 300, 500, 300), line(50, 100, 50, 300), line(500, 100, 500, 300))

    private fun ink(paint: (Int, Int) -> Int) = PlanRaster(width, height, ByteArray(width * height) { paint(it % width, it / width).toByte() })
    private fun wall(x: Int, y: Int) = x in 45..505 && y in 95..305 && (x < 55 || x > 495 || y < 105 || y > 295)

    /** On the wall of the top: a door from 90 to 130, a window from 170 to 230, a sliding door from 270 to 350 and a passage from 390 to 440. */
    private val plan = ink { x, y -> when {
        y in 95..105 && x in 90..130 -> 0
        x in 90..130 && y > 105 && abs(hypot(x - 90.0, y - 100.0) - 40) < 1 || abs(x - 90) < 1 && y in 105..140 -> 120
        y in 95..105 && x in 170..230 -> if (y == 95 || y == 100 || y == 105) 120 else 0
        y in 95..105 && x in 270..350 -> if (y == 98 && x < 315 || y == 102 && x > 305) 120 else 0
        y in 95..105 && x in 390..440 -> 0
        wall(x, y) -> 255
        else -> 0
    } }

    @Test fun eachOpeningIsWhereThePaintStops() {
        // The network took the window for a door and missed the others.
        val seen = PlanReading(room, listOf(FoundOpening(0, 125.0, 170.0, OpeningType.DOOR)), 10.0)
        val read = PaintedWalls(plan, 10.0).correct(seen)!!
        assertEquals("A passagem sem porta separa a parede em duas: ${read.walls}", 5, read.walls.size)
        val top = read.walls.indexOfFirst { it.start.y == 100.0 && it.end.y == 100.0 && it.start.x < 60 }
        val openings = read.openings.filter { it.wall == top }
        assertEquals(listOf(OpeningType.DOOR, OpeningType.WINDOW, OpeningType.DOOR), openings.map { it.type })
        assertEquals(DoorSwing(hingeAtStart = true, toTheRight = true), openings[0].swing)
        assertEquals("A folha da porta", 40.0, openings[0].leaf!!, 4.0)
        assertNull("De correr não gira", openings[2].swing)
        assertEquals(60.0, openings[1].width, 3.0)
        assertEquals(80.0, openings[2].width, 3.0)
        assertEquals(170.0, read.walls[top].start.x + openings[1].start, 3.0)
    }

    @Test fun aWallThatWasOnlyPartlySeenGoesOnToItsEnd() {
        val solid = ink { x, y -> if (wall(x, y)) 255 else 0 }
        val read = PaintedWalls(solid, 10.0).correct(PlanReading(listOf(line(200, 100, 400, 100)) + room.drop(1), emptyList(), 10.0))!!
        assertTrue("${read.walls}", read.walls.any { it.start.distanceTo(PlanPixel(50.0, 100.0)) < 3 && it.end.distanceTo(PlanPixel(500.0, 100.0)) < 3 })
        assertEquals("Dois pedaços da mesma parede são uma só", 4,
            PaintedWalls(solid, 10.0).correct(PlanReading(listOf(line(50, 100, 200, 100), line(300, 101, 500, 101)) + room.drop(1), emptyList(), 10.0))!!.walls.size)
    }

    @Test fun wallsWithOnlyTheirFacesDrawnAreLeftToTheNetwork() {
        val faces = ink { x, y -> if (wall(x, y) && !(x in 47..503 && y in 97..303 && (x < 53 || x > 497 || y < 103 || y > 297))) 255 else 0 }
        assertNull(PaintedWalls(faces, 10.0).correct(PlanReading(room, emptyList(), 10.0)))
        assertNotNull(PaintedWalls(plan, 10.0).correct(PlanReading(room, emptyList(), 10.0)))
    }

    @Test fun linesThatLeaveTheBuildingAreNotWalls() {
        val balcony = room + line(300, 300, 580, 300)
        val out = PlanReading(room.drop(2) + line(50, 100, 580, 100) + line(50, 300, 500, 300), listOf(FoundOpening(2, 460.0, 525.0, OpeningType.WINDOW)), 10.0)
        val read = LooseEnds.cut(out)
        assertEquals(500.0, read.walls[2].end.x, 1.0)
        assertTrue(read.openings.isEmpty())
        val stub = PlanReading(balcony, emptyList(), 10.0)
        assertEquals("Sem janela pode ser um muro", balcony, LooseEnds.cut(stub).walls)
    }
}
