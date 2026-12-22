package br.com.medidor.app.domain

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanTiltTest {
    private fun stroke(degrees: Double, length: Double) = Math.toRadians(degrees).let {
        PixelSegment(PlanPixel(100.0, 100.0), PlanPixel(100 + cos(it) * length, 100 + sin(it) * length))
    }

    @Test fun wallsAtRightAnglesLeanTheSame() {
        assertEquals(2.0, PlanTilt.degrees(listOf(stroke(2.1, 500.0), stroke(92.0, 300.0), stroke(181.9, 400.0), stroke(-88.0, 300.0))), .1)
        assertEquals(-17.0, PlanTilt.degrees(listOf(stroke(-17.0, 500.0), stroke(73.0, 300.0))), .1)
    }

    @Test fun anAngledWallDoesNotTurnTheRest() {
        assertEquals(0.0, PlanTilt.degrees(listOf(stroke(0.0, 600.0), stroke(90.0, 500.0), stroke(35.0, 300.0))), .1)
    }

    @Test fun withoutACommonDirectionNothingIsTurned() {
        assertEquals(0.0, PlanTilt.degrees(emptyList()), 0.0)
        assertEquals(0.0, PlanTilt.degrees((0 until 9).map { stroke(it * 10.0 - 38, 100.0) }), 0.0)
    }
}
