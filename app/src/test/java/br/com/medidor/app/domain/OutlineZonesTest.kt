package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class OutlineZonesTest {
    private val zones = OutlineZones(listOf(100.0 to 100.0, 300.0 to 100.0, 300.0 to 200.0, 100.0 to 200.0))

    @Test fun separatesTheObjectItsEdgesAndTheSurroundings() {
        assertEquals(OutlineZones.Zone.INSIDE, zones.of(200.0, 150.0))
        assertEquals(OutlineZones.Zone.EDGE, zones.of(299.0, 150.0))
        assertEquals(OutlineZones.Zone.EDGE, zones.of(305.0, 150.0))
        assertEquals(OutlineZones.Zone.AROUND, zones.of(340.0, 150.0))
        assertEquals(OutlineZones.Zone.AWAY, zones.of(400.0, 150.0))
    }

    @Test fun gridCoversTheObjectAndItsSurroundings() {
        val found = zones.grid(14).groupBy { (x, y) -> zones.of(x, y) }
        assertTrue(found.getValue(OutlineZones.Zone.INSIDE).size > 30)
        assertTrue(found.getValue(OutlineZones.Zone.AROUND).size > 60)
        assertNull(found[OutlineZones.Zone.AWAY])
    }

    @Test fun outlineWithoutAreaHasNoZones() {
        val line = OutlineZones(listOf(0.0 to 0.0, 1.0 to 1.0, 2.0 to 2.0))
        assertEquals(OutlineZones.Zone.AWAY, line.of(1.0, 1.0))
        assertTrue(line.grid(4).isEmpty())
    }
}
