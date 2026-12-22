package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class MeasurementMarginTest {
    @Test fun marginGrowsWithLengthSpreadAndDepth() {
        val base = MeasurementMargin.lengthMeters(.3, 0.0, false)!!
        assertEquals(.0036, base, .0001)
        assertTrue(MeasurementMargin.lengthMeters(3.0, 0.0, false)!! > base)
        assertTrue(MeasurementMargin.lengthMeters(.3, .01, false)!! > .01)
        assertTrue(MeasurementMargin.lengthMeters(.3, 0.0, true)!! > base)
        assertNull(MeasurementMargin.lengthMeters(Double.NaN, 0.0, false))
    }

    @Test fun areaMarginCombinesBothSides() {
        assertEquals(.0014, MeasurementMargin.area(.01, listOf(.1, .1), .01)!!, .0001)
    }
}
