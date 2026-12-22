package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallGroupsTest {
    private val groups = WallGroups(100.0)
    private fun box(left: Double, top: Double, right: Double, bottom: Double) = listOf(
        line(left, top, right, top), line(left, bottom, right, bottom), line(left, top, left, bottom), line(right, top, right, bottom))
    private fun line(x1: Double, y1: Double, x2: Double, y2: Double) = PixelSegment(PlanPixel(x1, y1), PlanPixel(x2, y2))

    private val house = box(150.0, 150.0, 750.0, 650.0) + line(400.0, 150.0, 400.0, 650.0)

    @Test fun theFrameIsTheClosedRectangleAroundEverything() {
        assertEquals(setOf(0, 1, 2, 3), groups.frame(box(10.0, 10.0, 890.0, 790.0) + house))
    }

    @Test fun aDoubleFrameGoesAwayWhole() {
        assertEquals((0..7).toSet(), groups.frame(box(10.0, 10.0, 890.0, 790.0) + box(30.0, 30.0, 870.0, 770.0) + house))
    }

    @Test fun theOutsideOfAHollowWallIsNotAFrame() {
        val rooms = box(165.0, 165.0, 390.0, 635.0) + box(405.0, 165.0, 735.0, 635.0)
        assertTrue(groups.frame(box(150.0, 150.0, 750.0, 650.0) + rooms).isEmpty())
    }

    @Test fun outerWallsWithADoorAreNotAFrame() {
        val studio = listOf(line(100.0, 100.0, 400.0, 100.0), line(480.0, 100.0, 700.0, 100.0)) + box(100.0, 100.0, 700.0, 600.0).drop(1)
        assertTrue(groups.frame(studio + box(200.0, 200.0, 600.0, 500.0)).isEmpty())
    }

    @Test fun aSinkIsASmallObjectAndARoomIsNot() {
        assertEquals(setOf(5, 6, 7, 8), groups.smallObjects(house + box(200.0, 300.0, 260.0, 345.0)))
    }

    @Test fun onlyWhatTouchesTheBuildingIsKept() {
        val alone = line(100.0, 60.0, 750.0, 60.0)
        val stub = line(400.0, 300.0, 520.0, 300.0)
        assertEquals(listOf(0, 1, 2, 3, 4, 6), groups.building(house + alone + stub))
        assertTrue(groups.building(emptyList()).isEmpty())
    }
}
