package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class MeasurementPathTest {
    private val room = listOf(Point3d(0.0, 0.0, 0.0), Point3d(3.0, 0.0, 0.0), Point3d(3.0, 0.0, 4.0), Point3d(3.0, 2.5, 4.0))

    @Test fun eachStretchIsMeasuredInTheOrderOfThePoints() {
        assertEquals(listOf(3.0, 4.0, 2.5), MeasurementPath.stretches(room))
        assertEquals(listOf(3.0), MeasurementPath.stretches(room.take(2)))
    }

    @Test fun thePathMayReturnToItsFirstPoint() {
        val around = listOf(room[0], room[1], room[2], room[0])
        assertEquals(12.0, MeasurementPath.stretches(around).sum(), 1e-9)
    }

    @Test fun onePointOrRepeatedPointsMeasureNothing() {
        assertTrue(MeasurementPath.stretches(emptyList()).isEmpty())
        assertTrue(MeasurementPath.stretches(room.take(1)).isEmpty())
        assertTrue(MeasurementPath.stretches(listOf(room[0], room[0].copy(x = .005))).isEmpty())
        assertTrue(MeasurementPath.stretches(room + Point3d(Double.NaN, 0.0, 0.0)).isEmpty())
    }
}
