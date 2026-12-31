package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class MeasurementMarginTest {
    private fun margin(length: Double = .3, distance: Double = 1.0, spread: Double = 0.0, depth: Boolean = false) =
        MeasurementMargin.length(length, distance, spread, depth)!!

    @Test fun marginGrowsWithLengthDistanceSpreadAndDepth() {
        assertEquals(.0036, margin(), .0001)
        assertTrue(margin(length = 3.0) > .03)
        assertTrue(margin(distance = 4.0) > .008)
        assertTrue(margin(spread = .01) > .01)
        assertTrue(margin(depth = true) > margin())
    }

    @Test fun areaAddsTheErrorOfBothSides() {
        // 1 m² with sides of 1 m ± 1.02 cm.
        assertEquals(.0204, MeasurementMargin.area(1.0, 1.0, 0.0, false)!!, .0001)
    }

    @Test fun knownDistanceErrorWidensTheMarginButNeverNarrowsIt() {
        assertEquals(.0153, MeasurementMargin.length(.3, .5, 0.0, true, .05)!!, .0004)
        assertEquals(margin(depth = true), MeasurementMargin.length(.3, 1.0, 0.0, true, .001)!!, 1e-9)
    }

    @Test fun invalidValuesHaveNoMargin() {
        assertNull(MeasurementMargin.length(Double.NaN, 1.0, 0.0, false))
        assertNull(MeasurementMargin.length(1.0, -1.0, 0.0, false))
        assertNull(MeasurementMargin.area(0.0, 1.0, 0.0, false))
    }

    @Test fun everyStretchOfAPathAddsTheErrorOfItsEnds() {
        fun path(stretches: Int) = MeasurementMargin.length(2.0, 3.0, 0.0, false, stretches = stretches)!!
        assertTrue(path(4) > path(1))
        assertTrue(path(4) < 4 * path(1))
        assertNull(MeasurementMargin.length(2.0, 3.0, 0.0, false, stretches = 0))
    }
}
