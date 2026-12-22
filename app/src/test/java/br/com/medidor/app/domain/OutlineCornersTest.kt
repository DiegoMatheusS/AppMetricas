package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutlineCornersTest {
    private val sheet = listOf(100.0 to 80.0, 397.0 to 95.0, 385.0 to 300.0, 90.0 to 290.0)

    private fun assertSheet(corners: List<Pair<Double, Double>>, tolerance: Double) {
        assertEquals(corners.toString(), 4, corners.size)
        for (corner in sheet) assertTrue("$corner em $corners",
            corners.minOf { hypot(it.first - corner.first, it.second - corner.second) } <= tolerance)
    }

    @Test fun wobblyEdgesBecomeStraight() {
        assertSheet(OutlineCorners.simplified(listOf(sheet[0], 250.0 to 85.0, sheet[1], 394.0 to 190.0, sheet[2],
            240.0 to 297.0, sheet[3])), .001)
    }

    @Test fun cutCornersAreExtendedToTheRealOne() {
        assertSheet(OutlineCorners.simplified(listOf(112.0 to 80.6, 385.0 to 94.4, 396.4 to 105.0, 385.6 to 290.0,
            375.0 to 299.7, 100.0 to 290.4, 90.5 to 280.0, 99.4 to 92.0)), 1.5)
    }

    @Test fun realCornersStay() {
        val lShape = listOf(0.0 to 0.0, 200.0 to 0.0, 200.0 to 60.0, 80.0 to 60.0, 80.0 to 200.0, 0.0 to 200.0)
        assertEquals(lShape, OutlineCorners.simplified(lShape))
        val triangle = listOf(0.0 to 0.0, 200.0 to 0.0, 90.0 to 150.0)
        assertEquals(triangle, OutlineCorners.simplified(triangle))
        assertEquals(sheet, OutlineCorners.simplified(sheet))
    }

    @Test fun roundObjectsDoNotLoseTheirShape() {
        for (count in listOf(8, 10, 12)) {
            val round = List(count) { 200 + 90 * cos(2 * PI * it / count) to 200 + 90 * sin(2 * PI * it / count) }
            assertEquals(round, OutlineCorners.simplified(round))
        }
    }
}
