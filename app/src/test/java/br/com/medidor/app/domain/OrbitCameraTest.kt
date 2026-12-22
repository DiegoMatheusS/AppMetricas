package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitCameraTest {
    private val origin = Point3d(0.0, 0.0, 0.0)
    private val left = Point3d(-1.0, 0.0, 0.0)
    private val right = Point3d(1.0, 0.0, 0.0)
    private val near = Point3d(0.0, -1.0, 0.0)
    private val far = Point3d(0.0, 1.0, 0.0)
    private val top = Point3d(0.0, 0.0, 1.0)

    @Test fun theViewerIsAboveTheModel() {
        for (elevation in listOf(.12, .65, 1.48)) {
            val camera = OrbitCamera(0.0, elevation, origin)
            assertTrue(camera.see(left).right < camera.see(right).right)
            assertTrue("O lado de perto fica embaixo na tela", camera.see(near).down > camera.see(far).down)
            assertTrue(camera.see(near).distance < camera.see(far).distance)
            assertTrue("O alto fica em cima na tela", camera.see(top).down < camera.see(origin).down)
            assertTrue("De cima, o alto está mais perto", camera.see(top).distance < camera.see(origin).distance)
        }
    }

    @Test fun turningMovesTheNearSideToTheRight() {
        val turned = OrbitCamera(PI / 2, .65, origin)
        assertEquals(1.0, turned.see(near).right, 1e-9)
        assertEquals(-1.0, turned.see(far).right, 1e-9)
    }

    @Test fun theViewIsNotMirroredNorStretched() {
        val a = Point3d(1.0, 2.0, 3.0)
        val b = Point3d(-2.0, .5, 1.0)
        val c = Point3d(.3, -1.0, 2.0)
        for (yaw in listOf(0.0, .75, 2.0, 4.0)) {
            val camera = OrbitCamera(yaw, .65, Point3d(.4, .2, 1.0))
            // Right, up and toward the viewer keep the hand of x, y and z.
            fun seen(p: Point3d) = camera.see(p).let { Point3d(it.right, -it.down, -it.distance) }
            fun triple(o: Point3d, p: Point3d, q: Point3d) =
                o.x * (p.y * q.z - p.z * q.y) - o.y * (p.x * q.z - p.z * q.x) + o.z * (p.x * q.y - p.y * q.x)
            fun minus(p: Point3d, q: Point3d) = Point3d(p.x - q.x, p.y - q.y, p.z - q.z)
            val corner = Point3d(0.0, 0.0, 0.0)
            val before = triple(minus(a, corner), minus(b, corner), minus(c, corner))
            val zero = seen(corner)
            assertEquals(before, triple(minus(seen(a), zero), minus(seen(b), zero), minus(seen(c), zero)), 1e-9)
        }
    }

    @Test fun theBallHoldsTheModelFromEverySide() {
        val faces = listOf(ModelFace(listOf(Point3d(1.0, 1.0, 0.0), Point3d(5.0, 1.0, 0.0), Point3d(5.0, 4.0, 2.6)), 0, 0))
        val bounds = ModelBounds(faces)
        for (step in 0..20) {
            val camera = OrbitCamera(step * .3, .12 + step * .06, bounds.center)
            faces.flatMap { it.corners }.map(camera::see).forEach {
                assertTrue(hypot(it.right, it.down) <= bounds.radius + 1e-9)
            }
        }
    }
}
