package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StairFinderTest {
    /** 8 x 8 m of paper at 50 pixels per meter. */
    private class Paper {
        val size = 400
        val values = ByteArray(size * size)
        fun line(ax: Double, ay: Double, bx: Double, by: Double, width: Int = 1) {
            for (y in (ay * 50).toInt() until (by * 50).toInt() + width) for (x in (ax * 50).toInt() until (bx * 50).toInt() + width) values[y * size + x] = -1
        }
        fun find(pixelsPerMeter: Double = 50.0) = StairFinder(PlanRaster(size, size, values), pixelsPerMeter).find()
        fun turned() = Paper().also { PlanRaster(size, size, values).turned().values.copyInto(it.values) }
    }

    /** Between two walls, with the arrow that shows the way up. */
    private fun stairs(steps: Int = 12, tread: Double = .28, width: Double = 1.0) = Paper().apply {
        line(2.0, 1.0, 2.0, 6.0, width = 7)
        line(2.0, 1.0, 7.0, 1.0, width = 7)
        repeat(steps + 1) { line(2.0, 2.0 + it * tread, 2.0 + width, 2.0 + it * tread) }
        line(2.0 + width, 2.0, 2.0 + width, 2.0 + steps * tread)
        line(2.0 + width / 2, 2.1, 2.0 + width / 2, 1.9 + steps * tread)
    }

    private fun assertBox(left: Double, top: Double, right: Double, bottom: Double, found: PixelSegment?) {
        assertNotNull(found)
        listOf(left to found!!.start.x, top to found.start.y, right to found.end.x, bottom to found.end.y)
            .forEach { (meters, pixels) -> assertEquals("$found", meters, pixels / 50, .1) }
    }

    @Test fun treadsBetweenWallsAreAStairInAnyDirection() {
        assertBox(2.0, 2.0, 3.0, 5.36, stairs().find())
        assertBox(2.0, 2.0, 5.36, 3.0, stairs().turned().find())
        assertBox(2.0, 2.0, 3.0, 5.36, stairs().find(pixelsPerMeter = 41.0))
        assertBox(2.0, 2.0, 3.0, 5.36, stairs().find(pixelsPerMeter = 60.0))
    }

    @Test fun oneTreadCanBeHidden() {
        val paper = stairs()
        for (y in 205 until 217) for (x in 108 until 150) paper.values[y * paper.size + x] = 0
        assertBox(2.0, 2.0, 3.0, 5.36, paper.find())
    }

    @Test fun otherThingsWithLinesAreNotStairs() {
        assertNull("Nada desenhado", Paper().find())
        assertNull("Tábuas de um deque", stairs(steps = 30, tread = .12, width = 1.5).find())
        assertNull("Poucas linhas: uma estante", stairs(steps = 3).find())
        assertNull("Um piso inteiro", stairs(width = 4.5).find())
        assertNull("Ladrilhos", stairs(width = 2.4).apply { repeat(8) { line(2.3 + it * .3, 2.0, 2.3 + it * .3, 5.36) } }.find())
    }
}
