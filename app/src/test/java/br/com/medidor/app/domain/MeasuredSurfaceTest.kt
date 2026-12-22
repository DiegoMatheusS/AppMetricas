package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class MeasuredSurfaceTest {
    private val eye = Point3d(0.0, 1.0, 0.6)
    private val table = SurfacePlane(Point3d(0.0, 0.0, 0.0), Point3d(0.0, 1.0, 0.0))
    private val random = Random(5)
    private fun noise(size: Double) = (random.nextDouble() * 2 - 1) * size
    private fun grid(height: (Double, Double) -> Double) = (0..15).map {
        val x = (it % 4) * .06 - .09
        val z = (it / 4) * .05 - .075
        Point3d(x, height(x, z), z)
    }

    @Test fun flatObjectUsesTheTrackedPlane() {
        val result = MeasuredSurface.find(grid { _, _ -> noise(.006) }, eye, table)!!
        assertFalse(result.raised)
        assertEquals(table, result.plane)
    }

    @Test fun boxTopKeepsTheTableDirectionAndAveragesTheHeight() {
        val result = MeasuredSurface.find(grid { _, _ -> .20 + noise(.008) }, eye, table)!!
        assertTrue(result.raised)
        assertEquals(table.normal, result.plane.normal)
        assertEquals(.20, result.plane.height(Point3d(0.0, 0.0, 0.0)).let { -it }, .004)
    }

    @Test fun cornersOnTheTopAreNotEnlargedByParallax() {
        val plane = MeasuredSurface.find(grid { _, _ -> .20 + noise(.008) }, eye, table)!!.plane
        val a = Point3d(-.15, .20, .1); val b = Point3d(.15, .20, .1)
        fun seen(p: Point3d, on: SurfacePlane) = on.intersect(eye, Point3d(p.x - eye.x, p.y - eye.y, p.z - eye.z))!!
        assertEquals(.30, MeshGeometry.distance(seen(a, plane), seen(b, plane)), .003)
        assertTrue(MeshGeometry.distance(seen(a, table), seen(b, table)) > .36)
    }

    @Test fun someBackgroundSamplesDoNotMoveTheSurface() {
        val samples = grid { _, _ -> .20 + noise(.004) }.mapIndexed { i, p -> if (i % 5 == 0) p.copy(y = .02) else p }
        assertEquals(.20, -MeasuredSurface.find(samples, eye, table)!!.plane.height(Point3d(0.0, 0.0, 0.0)), .004)
    }

    @Test fun inclinedSurfaceIsFittedWithoutATrackedPlane() {
        val samples = grid { x, _ -> .1 + x * .5 + noise(.002) }
        val plane = MeasuredSurface.find(samples, eye, null)!!.plane
        assertTrue(listOf(-.09, 0.0, .09).all { abs(plane.height(Point3d(it, .1 + it * .5, 0.0))) < .003 })
    }

    @Test fun scatteredOrFewSamplesAreRejected() {
        assertNull(MeasuredSurface.find(grid { _, _ -> .3 + noise(.2) }, eye, null))
        assertNull(MeasuredSurface.find(grid { _, _ -> .2 }.take(4), eye, null))
    }

    @Test fun raysAwayFromThePlaneHaveNoIntersection() {
        assertNull(table.intersect(eye, Point3d(0.0, 1.0, 0.0)))
        assertNull(table.intersect(eye, Point3d(1.0, 0.0, 0.0)))
    }

    /** Depth that is wrong by the same proportion everywhere, as seen from the camera. */
    private fun shifted(points: List<Point3d>, factor: Double) = points.map {
        Point3d(eye.x + (it.x - eye.x) * factor, eye.y + (it.y - eye.y) * factor, eye.z + (it.z - eye.z) * factor)
    }
    private val beside = (0..7).map { Point3d(if (it % 2 == 0) -.2 else .2, 0.0, it * .04 - .14) }

    @Test fun thinObjectIsNoticedByComparingItWithTheTableBesideIt() {
        for (factor in listOf(.985, 1.0, 1.015)) {
            val inside = shifted(grid { _, _ -> .02 + noise(.004) }, factor)
            val result = MeasuredSurface.find(inside, eye, table, shifted(beside, factor))!!
            assertTrue("fator $factor", result.raised)
            assertEquals("fator $factor", .02, -result.plane.height(Point3d(0.0, 0.0, 0.0)), .003)
        }
    }

    @Test fun flatPaperStaysOnTheTableWhenDepthIsShifted() {
        for (factor in listOf(.98, 1.02)) {
            val result = MeasuredSurface.find(shifted(grid { _, _ -> noise(.004) }, factor), eye, table, shifted(beside, factor))!!
            assertFalse("fator $factor", result.raised)
        }
    }

    @Test fun aSupportFacingAwayFromTheCameraGivesTheSameHeight() {
        val flipped = SurfacePlane(table.point, Point3d(0.0, -1.0, 0.0))
        val result = MeasuredSurface.find(grid { _, _ -> .1 }, eye, flipped, beside)!!
        assertTrue(result.raised)
        assertEquals(0.0, result.plane.height(Point3d(0.0, .1, 0.0)), .001)
    }

    @Test fun surroundingsOnAnotherLevelAreIgnored() {
        val floor = beside.map { it.copy(y = -.7) }
        val result = MeasuredSurface.find(grid { _, _ -> .1 }, eye, table, floor)!!
        assertEquals(.1, -result.plane.height(Point3d(0.0, 0.0, 0.0)), .001)
    }
}
