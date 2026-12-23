package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaskPlanReaderTest {
    private class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        operator fun contains(place: Pair<Int, Int>) = place.first in left until right && place.second in top until bottom
    }

    private fun mask(vararg boxes: Box) = PlanRaster(500, 400, ByteArray(500 * 400) { at -> if (boxes.any { at % 500 to at / 500 in it }) -1 else 0 })

    /** Two rooms of 4 x 5 m at 50 pixels per meter, with walls of 16 cm. */
    private val rooms = arrayOf(Box(46, 46, 454, 54), Box(46, 296, 454, 304), Box(46, 46, 54, 304), Box(446, 46, 454, 304), Box(246, 46, 254, 304))

    @Test fun wallsMeetInTheMiddleOfTheOnesTheyReach() {
        val plan = MaskPlanReader(PlanMasks(mask(*rooms), mask(), mask())).read()!!
        assertEquals(8.0, plan.thickness, 1.0)
        assertEquals(5, plan.walls.size)
        assertTrue("${plan.walls}", plan.walls.any { it.start.distanceTo(PlanPixel(50.0, 50.0)) < 1 && it.end.distanceTo(PlanPixel(450.0, 50.0)) < 1 })
        assertTrue("${plan.walls}", plan.walls.any { it.start.distanceTo(PlanPixel(250.0, 50.0)) < 1 && it.end.distanceTo(PlanPixel(250.0, 300.0)) < 1 })
        assertTrue(plan.openings.isEmpty())
    }

    @Test fun doorsAndWindowsAreCutFromTheirWalls() {
        val plan = MaskPlanReader(PlanMasks(mask(*rooms), mask(Box(246, 100, 254, 140)), mask(Box(100, 46, 175, 54)))).read()!!
        val door = plan.openings.single { it.type == OpeningType.DOOR }
        assertEquals("Na parede do meio", 250.0, plan.walls[door.wall].start.x, 1.0)
        assertEquals(50.0, door.start, 1.5)
        assertEquals(40.0, door.width, 1.5)
        val window = plan.openings.single { it.type == OpeningType.WINDOW }
        assertEquals("Na parede de cima", 50.0, plan.walls[window.wall].start.y, 1.0)
        assertEquals(75.0, window.width, 1.5)
        assertEquals("Porta de 80 cm e parede de 16 cm", 50.0, PlanSize.pixelsPerMeter(plan), 2.5)
    }

    @Test fun aHoleInTheMaskDoesNotBreakAWallAndLooseMarksAreLeftOut() {
        val broken = mask(*rooms.drop(1).toTypedArray(), Box(46, 46, 300, 54), Box(309, 46, 454, 54), Box(300, 150, 330, 158))
        val plan = MaskPlanReader(PlanMasks(broken, mask(), mask())).read()!!
        assertEquals("${plan.walls}", 5, plan.walls.size)
        assertEquals(400.0, plan.walls.filter { abs(it.start.y - 50) < 1 && abs(it.end.y - 50) < 1 }.maxOf { it.vector.length }, 1.0)
    }

    @Test fun blankPaperHasNoPlan() {
        assertNull(MaskPlanReader(PlanMasks(mask(), mask(), mask())).read())
        assertNull(MaskPlanReader(PlanMasks(mask(Box(100, 100, 130, 108)), mask(), mask())).read())
    }

    @Test fun theHalfMoonTellsADoorAndItsSide() {
        // Hinge at the start of the opening, leaf up the image: to the left of who walks along the wall.
        val start = PlanPixel(100.0, 200.0)
        fun ink(hinge: PlanPixel, up: Boolean) = PlanRaster(300, 400, ByteArray(300 * 400) {
            val x = it % 300 + .5
            val y = it / 300 + .5
            val arc = abs(hypot(x - hinge.x, y - hinge.y) - 40) < 1 && (y < hinge.y) == up && x in 100.0..140.0
            val leaf = abs(x - hinge.x) < 1 && if (up) y in hinge.y - 40..hinge.y else y in hinge.y..hinge.y + 40
            if (arc || leaf) -1 else 0
        })
        val end = PlanPixel(140.0, 200.0)
        assertEquals(DoorSwing(hingeAtStart = true, toTheRight = false), DoorArc(ink(start, true)).find(start, end, 8.0)?.swing)
        assertEquals(DoorSwing(hingeAtStart = false, toTheRight = true), DoorArc(ink(end, false)).find(start, end, 8.0)?.swing)
        assertNotNull("Vista ao contrário, a mesma porta", DoorArc(ink(start, true)).find(end, start, 8.0))
        assertNull("Duas linhas retas são uma janela", DoorArc(PlanRaster(300, 400, ByteArray(300 * 400) {
            if (it / 300 == 197 || it / 300 == 203) -1 else 0
        })).find(start, end, 8.0))
    }
}
