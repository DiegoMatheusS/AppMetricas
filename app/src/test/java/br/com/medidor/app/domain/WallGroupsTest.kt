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

    @Test fun onlyWhatTouchesTheBuildingIsKept() {
        val alone = line(100.0, 60.0, 750.0, 60.0)
        val stub = line(400.0, 300.0, 520.0, 300.0)
        assertEquals(listOf(0, 1, 2, 3, 4, 6), groups.building(house + alone + stub))
        assertTrue(groups.building(emptyList()).isEmpty())
    }
}
