package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallBarsTest {
    private fun raster(width: Int, height: Int, drawn: (Int, Int) -> Boolean) =
        PlanRaster(width, height, ByteArray(width * height) { if (drawn(it % width, it / width)) -1 else 0 })

    @Test fun findsABandWithItsMiddleAndThickness() {
        val bar = WallBars.find(raster(200, 60) { x, y -> x in 20 until 180 && y in 25 until 35 }, 20, 100).single()
        assertEquals(30.0, bar.offset, .01)
        assertEquals(20, bar.start)
        assertEquals(180, bar.end)
        assertEquals(10.0, bar.thickness, .01)
        assertEquals(0.0, bar.slope, .001)
    }

    @Test fun aThickWallSeenFromItsSideIsNotManyBands() {
        assertTrue(WallBars.find(raster(60, 200) { x, _ -> x in 20 until 45 }, 20, 100).isEmpty())
    }

    @Test fun whatCrossesAWallDoesNotBreakIt() {
        val bar = WallBars.find(raster(200, 100) { x, y -> y in 45 until 55 || x in 95 until 105 }, 20, 100).single()
        assertEquals(0 to 200, bar.start to bar.end)
        assertEquals(50.0, bar.offset, .01)
    }

    @Test fun followsAWallThatLeansALittle() {
        val bar = WallBars.find(raster(400, 60) { x, y -> y - (20 + x * .02) in 0.0..8.0 }, 20, 100).single()
        assertEquals(.02, bar.slope, .004)
        assertEquals(24.0, bar.offsetAt(0.0), 1.0)
        assertEquals(32.0, bar.offsetAt(400.0), 1.0)
    }

    @Test fun aGapLeavesTwoBands() {
        val bars = WallBars.find(raster(200, 40) { x, y -> y in 15 until 25 && x !in 80 until 120 }, 20, 100)
        assertEquals(listOf(0 to 80, 120 to 200), bars.map { it.start to it.end }.sortedBy { it.first })
    }
}
