package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeFocusTest {
    private val width = TiledRoom.WIDTH
    private val height = TiledRoom.HEIGHT

    /** What the model would answer for an image in which the thing is where [inside] says. */
    private fun answer(quality: Double = .95, inside: (x: Double, y: Double) -> Boolean): PieceAnswer {
        val view = PieceModelView(width, height)
        val cells = PieceModelView.WIDTH / PieceModelView.CELL
        val rows = PieceModelView.HEIGHT / PieceModelView.CELL
        return PieceAnswer(cells, rows, FloatArray(cells * rows) {
            val at = view.toPicture(PlanPixel((it % cells + .5) * PieceModelView.CELL, (it / cells + .5) * PieceModelView.CELL))
            if (at.x > 0 && at.y > 0 && at.x < width && at.y < height && inside(at.x, at.y)) 10f else -10f
        }, quality)
    }

    private fun touched(x: Double, y: Double, vararg answers: PieceAnswer) = TouchedObject.find(width, height, x, y) { answers.toList() }

    private fun box(left: Int, top: Int, right: Int, bottom: Int): (Double, Double) -> Boolean = { x, y -> x > left && x < right && y > top && y < bottom }

    private fun boxIn(camera: TiledRoom.Camera): TouchedObject {
        val inside = answer { x, y -> camera.covered(plus(camera.eye, times(camera.ray(x, y), 9.0))) }
        val (x, y) = checkNotNull(camera.pixel(Point3d(0.0, .15, 0.0)))
        return checkNotNull(touched(x, y, inside))
    }

    private fun edge(id: Int, a: Point3d, b: Point3d) = EdgeMap.Edge(id, a, b, .01, openA = false, openB = false, firm = true)

    private val real = TiledRoom.edges.mapIndexed { index, it -> edge(index, it.a, it.b) }

    private fun focus(camera: TiledRoom.Camera): EdgeFocus {
        val top = Point3d(0.0, .15, 0.0)
        return EdgeFocus(camera.eye, checkNotNull(unit(minus(top, camera.eye))), 1.0).apply { assertTrue(add(EdgeFocus.Look(camera.view, boxIn(camera)), real)) }
    }

    @Test fun theLargestAnswerUnderTheFingerIsTheObject() {
        val label = answer(inside = box(300, 200, 340, 240))
        val whole = answer(quality = .8, inside = box(200, 100, 440, 380))
        val found = checkNotNull(touched(320.0, 220.0, label, whole))
        assertTrue(found.contains(210.0, 370.0))
        assertFalse(found.contains(190.0, 220.0))
        assertTrue("O contorno conta como parte", found.reaches(197.0, 220.0))
        assertTrue(found.whole)
        assertEquals(240.0 * 280 / (width * height), found.share, .01)
    }

    @Test fun aGuessOrTheWholeImageIsNotAnObject() {
        assertNull(touched(320.0, 220.0, answer(quality = .5, inside = box(200, 100, 440, 380))))
        assertNull(touched(320.0, 220.0, answer { _, _ -> true }))
        assertNull(touched(20.0, 20.0, answer(inside = box(200, 100, 440, 380))))
    }

    @Test fun whatLeavesTheImageIsNotWhole() {
        assertFalse(checkNotNull(touched(320.0, 420.0, answer(inside = box(0, 300, 640, 480)))).whole)
    }

    @Test fun onlyTheEdgesOfTheTouchedBoxStay() {
        val camera = TiledRoom.walk(.3, 3)[1]
        val own = focus(camera).own(real).map { TiledRoom.edges[it.id] }
        // The edges in view; the joints of the floor that pass behind the box are not its own.
        assertTrue(own.count { it.onBox } >= 7)
        assertEquals(0, own.count { !it.onBox })
    }

    @Test fun aLookAtSomethingElseIsRefused() {
        val cameras = TiledRoom.walk(.3, 3)
        val focus = focus(cameras[0])
        val floor = checkNotNull(touched(320.0, 460.0, answer(inside = box(0, 440, 640, 480))))
        assertFalse(focus.add(EdgeFocus.Look(cameras[2].view, floor), real))
        assertTrue(focus.add(EdgeFocus.Look(cameras[2].view, boxIn(cameras[2])), real))
    }

    @Test fun theTouchedPointIsAsFarAsItsEdges() {
        val camera = TiledRoom.walk(.3, 3)[1]
        val focus = focus(camera)
        assertEquals(1.0, MeshGeometry.distance(camera.eye, focus.place(emptyList())), 1e-9)
        val seen = focus.own(real).filter { camera.sees(plus(it.middle, Point3d(0.0, .001, .001))) }
        assertEquals(0.0, MeshGeometry.distance(focus.place(seen), Point3d(0.0, .15, 0.0)), .06)
    }
}
