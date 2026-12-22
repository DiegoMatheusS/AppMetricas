package br.com.medidor.app.domain

import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AimSurfaceTest {
    private val eye = Point3d(0.0, .45, .15)
    private val ray = unit(Point3d(0.0, -.45, -.15))
    private val table = SurfacePlane(Point3d(0.0, 0.0, 0.0), Point3d(0.0, 1.0, 0.0))
    private val floor = SurfacePlane(Point3d(0.0, -.75, 0.0), Point3d(0.0, 1.0, 0.0))
    private val away = MeshGeometry.distance(eye, Point3d(0.0, 0.0, 0.0))

    private fun unit(p: Point3d) = sqrt(p.x * p.x + p.y * p.y + p.z * p.z).let { Point3d(p.x / it, p.y / it, p.z / it) }

    /** What the looks around the crosshair see on a surface, with a little noise. */
    private fun seen(surface: (Point3d) -> SurfacePlane, noise: Double = .002): List<Point3d> {
        val random = Random(5)
        val right = Point3d(1.0, 0.0, 0.0)
        val up = Point3d(ray.y * right.z - ray.z * right.y, ray.z * right.x - ray.x * right.z, ray.x * right.y - ray.y * right.x)
        return AimSurface.looks.map { (a, b) ->
            val look = unit(Point3d(ray.x + a * right.x + b * up.x, ray.y + a * right.y + b * up.y, ray.z + a * right.z + b * up.z))
            val hit = surface(look).intersect(eye, look)!!
            val shift = random.nextGaussian() * noise
            Point3d(hit.x + look.x * shift, hit.y + look.y * shift, hit.z + look.z * shift)
        }
    }

    private fun assertAt(x: Double, y: Double, z: Double, actual: Point3d?) {
        assertNotNull(actual)
        assertEquals(0.0, MeshGeometry.distance(Point3d(x, y, z), actual!!), .006)
    }

    @Test fun trackedPlaneIsUsedWhenThePointsAgree() {
        val aimed = AimSurface.locate(eye, ray, listOf(table), away, seen({ table }))!!
        assertAt(0.0, 0.0, 0.0, aimed.position)
        assertEquals(0, aimed.support)
    }

    @Test fun floorSeenThroughThePlainTableIsNotMarked() {
        val aimed = AimSurface.locate(eye, ray, listOf(floor), away, seen({ table }))!!
        assertAt(0.0, 0.0, 0.0, aimed.position)
        assertNull(aimed.support)
        assertNull(AimSurface.locate(eye, ray, listOf(floor), away, emptyList()))
    }

    @Test fun theRightPlaneWinsEvenBehindAnother() {
        val aimed = AimSurface.locate(eye, ray, listOf(floor, table), away, seen({ table }))!!
        assertAt(0.0, 0.0, 0.0, aimed.position)
    }

    @Test fun guessedDepthAloneNeverGivesAPoint() {
        assertNull(AimSurface.locate(eye, ray, emptyList(), away * 13, emptyList()))
        assertNull(AimSurface.locate(eye, ray, listOf(table), away * 13, emptyList()))
    }

    @Test fun trackedPlaneIsEnoughWhenNothingContradictsIt() {
        assertAt(0.0, 0.0, 0.0, AimSurface.locate(eye, ray, listOf(table), away * 1.04, emptyList())?.position)
        assertAt(0.0, 0.0, 0.0, AimSurface.locate(eye, ray, listOf(table), null, emptyList())?.position)
        assertNull(AimSurface.locate(eye, ray, listOf(table), null, listOf(Point3d(0.0, .1, .1 / 3))))
    }

    @Test fun pointOnTopOfABoxIsMarkedOnTheBox() {
        val top = SurfacePlane(Point3d(0.0, .1, 0.0), Point3d(0.0, 1.0, 0.0))
        val aimed = AimSurface.locate(eye, ray, listOf(table), null, seen({ top }))!!
        assertAt(0.0, .1, .1 / 3, aimed.position)
        assertNull(aimed.support)
    }

    @Test fun surfaceWithoutPlaneComesFromTheTrustedPoints() {
        val ramp = SurfacePlane(Point3d(0.0, 0.0, 0.0), unit(Point3d(.4, 1.0, .1)))
        val aimed = AimSurface.locate(eye, ray, emptyList(), null, seen({ ramp }))!!
        assertAt(0.0, 0.0, 0.0, aimed.position)
        assertEquals(1.0, abs(aimed.surface.normal.x * ramp.normal.x + aimed.surface.normal.y * ramp.normal.y +
            aimed.surface.normal.z * ramp.normal.z), .03)
    }

    @Test fun flatSurfaceWithoutPlaneIsExactlyLevelSoTheOtherCornersFit() {
        val aimed = AimSurface.locate(eye, ray, emptyList(), null, seen({ table }, noise = .004))!!
        assertAt(0.0, 0.0, 0.0, aimed.position)
        assertEquals(1.0, abs(aimed.surface.normal.y), 1e-9)
    }

    @Test fun cardNearbyGivesTheSurfaceWithoutAnyOtherPoint() {
        assertAt(0.0, 0.0, 0.0, AimSurface.locate(eye, ray, emptyList(), away * 13, emptyList(), table)?.position)
        val top = SurfacePlane(Point3d(0.0, .1, 0.0), Point3d(0.0, 1.0, 0.0))
        assertAt(0.0, .1, .1 / 3, AimSurface.locate(eye, ray, emptyList(), null, seen({ top }), table)?.position)
    }

    @Test fun nextCornersStayOnTheSurfaceOfTheFirst() {
        assertAt(0.0, 0.0, 0.0, AimSurface.on(table, eye, ray, seen({ table })))
        assertAt(0.0, 0.0, 0.0, AimSurface.on(table, eye, ray, emptyList()))
        assertNull(AimSurface.on(table, eye, ray, seen({ floor })))
        assertNull(AimSurface.on(table, eye, Point3d(0.0, 1.0, 0.0), emptyList()))
    }

    @Test fun mostLooksAreNextToTheCrosshair() {
        assertEquals(51, AimSurface.looks.size)
        assertEquals(29, AimSurface.looks.count { (a, b) -> sqrt(a * a + b * b) < .0524 })
    }

    @Test fun targetNeedsPointsThatAgreeOnTheDistance() {
        assertAt(0.0, 0.0, 0.0, AimSurface.target(eye, ray, seen({ table })))
        assertNull(AimSurface.target(eye, ray, emptyList()))
        val random = Random(9)
        val scattered = seen({ table }).map {
            val far = 1 + random.nextDouble() * 4
            Point3d(eye.x + (it.x - eye.x) * far, eye.y + (it.y - eye.y) * far, eye.z + (it.z - eye.z) * far)
        }
        assertNull(AimSurface.target(eye, ray, scattered))
    }
}
