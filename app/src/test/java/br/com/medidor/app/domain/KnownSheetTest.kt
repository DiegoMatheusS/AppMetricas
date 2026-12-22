package br.com.medidor.app.domain

import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownSheetTest {
    private val eye = Point3d(.05, .42, .22)

    private fun lying(long: Double, short: Double, turn: Double = .4, x: Double = .0, height: Double = 0.0) =
        listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (a, b) ->
            val u = a * long / 2
            val v = b * short / 2
            Point3d(x + u * cos(turn) - v * sin(turn), height, u * sin(turn) + v * cos(turn))
        }
    private fun hung(long: Double, short: Double) =
        listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (a, b) -> Point3d(a * long / 2, .42 + b * short / 2, -.3) }

    private fun rays(corners: List<Point3d>, noise: Double = 0.0, from: Point3d = eye, seed: Long = 3): List<Point3d> {
        val random = Random(seed)
        return corners.map {
            val away = MeshGeometry.distance(it, from)
            Point3d((it.x - from.x) / away + random.nextGaussian() * noise, (it.y - from.y) / away + random.nextGaussian() * noise,
                (it.z - from.z) / away + random.nextGaussian() * noise)
        }
    }

    @Test fun cardGivesTheDistanceFromASingleImage() {
        for (turn in listOf(0.0, .4, 1.1, 1.57, 2.6)) for (seed in 1L..6L) {
            val fix = KnownSheet.locate(eye, rays(lying(.0856, .05398, turn), .0008, seed = seed), ReferenceSheet.CARD)
            assertNotNull("giro $turn", fix)
            assertEquals(0.0, fix!!.plane.point.y, .012)
            assertEquals(1.0, abs(fix.plane.normal.y), 1e-9)
            assertTrue(fix.error in 0.01..0.03)
        }
    }

    @Test fun sheetOnAWallGivesItsDistanceToo() {
        val fix = KnownSheet.locate(eye, rays(hung(.297, .210), .0008), ReferenceSheet.A4)!!
        assertEquals(-.3, fix.center.z, .01)
        assertEquals(0.0, fix.plane.normal.y, 1e-9)
    }

    @Test fun otherShapesAreNotTakenForTheCard() {
        assertNull(KnownSheet.locate(eye, rays(lying(.297, .210)), ReferenceSheet.CARD))
        assertNull(KnownSheet.locate(eye, rays(lying(.0856, .05398)), ReferenceSheet.A4))
        assertNull(KnownSheet.locate(eye, rays(lying(.08, .08)), ReferenceSheet.CARD))
        assertNull(KnownSheet.locate(eye, rays(lying(.0856, .05398)).take(3), ReferenceSheet.CARD))
        val bent = lying(.0856, .05398).toMutableList().also { it[1] = Point3d(it[1].x + .02, 0.0, it[1].z) }
        assertNull(KnownSheet.locate(eye, rays(bent), ReferenceSheet.CARD))
    }

    @Test fun cardTooFarToBeMeasuredIsIgnored() {
        val far = Point3d(.05, 2.4, .6)
        assertNull(KnownSheet.locate(far, rays(lying(.0856, .05398), from = far), ReferenceSheet.CARD))
    }

    @Test fun referenceIsKeptWhileItLeavesTheImageButOnlyForObjectsBesideIt() {
        val reference = SheetReference()
        val down = Point3d(0.0, -1.0, 0.0)
        fun look(x: Double, at: Long) = reference.observe(
            KnownSheet.locate(eye, rays(lying(.0856, .05398, x = x), .0005, seed = at), ReferenceSheet.CARD)!!, at)
        look(0.0, 100)
        assertNull(reference.surface(eye, down, 100))
        look(0.0, 300); look(0.0, 500)
        assertEquals(0.0, reference.surface(eye, down, 5_000)!!.point.y, .008)
        assertNotNull(reference.corners(5_000))
        assertNull(reference.surface(Point3d(2.0, .4, 0.0), down, 5_000))
        assertNull(reference.surface(eye, down, 11_000))
        look(.2, 11_100); look(.2, 11_300)
        assertEquals(.2, reference.surface(eye, down, 11_400)!!.point.x, .01)
    }

    @Test fun oneOddOutlineDoesNotMoveTheReference() {
        val reference = SheetReference()
        val fix = KnownSheet.locate(eye, rays(lying(.0856, .05398)), ReferenceSheet.CARD)!!
        val odd = KnownSheet.locate(eye, rays(lying(.0856, .05398, x = .25)), ReferenceSheet.CARD)!!
        repeat(3) { reference.observe(fix, it * 200L + 1) }
        reference.observe(odd, 800)
        assertEquals(0.0, reference.surface(eye, Point3d(0.0, -1.0, 0.0), 900)!!.point.x, .005)
        repeat(4) { reference.observe(odd, 1000 + it * 200L) }
        assertEquals(.25, reference.surface(eye, Point3d(0.0, -1.0, 0.0), 1800)!!.point.x, .01)
    }
}
