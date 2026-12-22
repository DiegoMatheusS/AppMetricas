package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class AngledPlanWallsTest {
    private fun stroke(ax: Int, ay: Int, bx: Int, by: Int) =
        PixelSegment(PlanPixel(ax.toDouble(), ay.toDouble()), PlanPixel(bx.toDouble(), by.toDouble()))

    @Test fun bothEdgesOfAWallBecomeOneLineBetweenThem() {
        val merged = AngledPlanWalls.merge(listOf(stroke(100, 100, 600, 350), stroke(600, 354, 100, 104)), 8.0).single()
        assertEquals(101.0, merged.start.y, 1.5)
        assertEquals(352.0, merged.end.y, 1.5)
        assertEquals(500.0, merged.end.x - merged.start.x, 5.0)
    }

    @Test fun aBrokenStrokeGoesFromItsFirstToItsLastEnd() {
        val merged = AngledPlanWalls.merge(listOf(stroke(300, 300, 500, 500), stroke(100, 100, 295, 295)), 5.0).single()
        assertEquals(400 * kotlin.math.sqrt(2.0), merged.vector.length, 1.0)
    }

    @Test fun crossingWallsRemainSeparate() {
        assertEquals(2, AngledPlanWalls.merge(listOf(stroke(50, 50, 400, 400), stroke(50, 400, 400, 50)), 5.0).size)
    }

    @Test fun largeGapsArePreserved() {
        assertEquals(2, AngledPlanWalls.merge(listOf(stroke(50, 50, 150, 150), stroke(300, 300, 400, 400)), 5.0).size)
    }

    private fun mask(drawn: (PlanPixel) -> Boolean) =
        PlanRaster(400, 400, ByteArray(400 * 400) { if (drawn(PlanPixel(it % 400 + .5, it / 400 + .5))) -1 else 0 })

    @Test fun aStrokeAlongTheEdgeOfAWallMovesToItsMiddle() {
        val wall = stroke(50, 60, 350, 260)
        val across = wall.vector.unit()!!.normal()
        val edge = PixelSegment(wall.at(.05) + across * 6.0, wall.at(.95) + across * 2.0)
        val body = AngledPlanWalls.body(edge, mask { wall.distanceTo(it) <= 8 }, 40.0)!!
        assertEquals(16.0, body.thickness, 1.5)
        assertEquals(0.0, wall.line!!.distanceTo(body.segment.start), 1.0)
        assertEquals(0.0, wall.line!!.distanceTo(body.segment.end), 1.0)
    }

    @Test fun aLineAcrossATableIsNotAnAngledWall() {
        val table = AngledPlanWalls.body(stroke(102, 105, 198, 145), mask { it.x in 100.0..200.0 && it.y in 100.0..150.0 }, 60.0)
        assertFalse(table != null && AngledPlanWalls.isAngled(table.segment))
        assertNull(AngledPlanWalls.body(stroke(50, 60, 350, 260), mask { false }, 40.0))
    }
}
