package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KnownPlacesTest {
    private val camera = TiledRoom.walk(.3, 3)[1]
    private fun sight(a: Point3d, b: Point3d) =
        EdgeSight(camera.eye, checkNotNull(unit(minus(a, camera.eye))), checkNotNull(unit(minus(b, camera.eye))), .002)
    private val front = sight(Point3d(-.13, .15, .06), Point3d(.17, .15, .06))

    @Test fun thePointsBesideAnEdgeTellHowFarItIs() {
        val points = listOf(Point3d(-.1, .15, .05), Point3d(.1, .14, .06), Point3d(.02, .15, .05))
        assertEquals(MeshGeometry.distance(camera.eye, Point3d(0.0, .15, .06)), checkNotNull(KnownPlaces(camera.view, points).beside(front)), .03)
    }

    @Test fun pointsFarFromTheEdgeSayNothing() {
        assertNull(KnownPlaces(camera.view, listOf(Point3d(0.0, 0.0, .45), Point3d(0.0, 1.0, 3.0))).beside(front))
        assertNull(KnownPlaces(camera.view, emptyList()).beside(front))
    }
}
