package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class PointSettlerTest {
    @Test fun medianDiscardsASingleWrongDepthReading() {
        val settler = PointSettler(Point3d(0.0, 0.0, 1.30), 0)
        listOf(1.001, .999, 1.0, 1.002, .998, 1.0).forEachIndexed { i, z ->
            assertFalse(settler.finished(100L * i))
            settler.add(Point3d(0.0, 0.0, z), 100L * (i + 1))
        }
        assertTrue(settler.finished(600))
        assertEquals(1.0, settler.position.z, .0011)
    }

    @Test fun missingReadingsEndByTimeAndKeepTheTouchedPoint() {
        val settler = PointSettler(Point3d(1.0, 2.0, 3.0), 1000)
        assertFalse(settler.wantsSample(1030))
        settler.add(null, 1100)
        assertFalse(settler.finished(1200))
        assertTrue(settler.finished(2500))
        assertEquals(Point3d(1.0, 2.0, 3.0), settler.position)
    }
}
