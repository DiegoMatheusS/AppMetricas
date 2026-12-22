package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingOutlineTest {
    private val sheet = listOf(Point3d(-.15, 0.0, -.1), Point3d(.15, 0.0, -.1), Point3d(.15, 0.0, .1), Point3d(-.15, 0.0, .1))

    private fun rays(eye: Point3d, corners: List<Point3d> = sheet) = corners.map {
        val size = MeshGeometry.distance(eye, it)
        Point3d((it.x - eye.x) / size, (it.y - eye.y) / size, (it.z - eye.z) / size)
    }

    /** Angle, in radians, between where the outline is drawn and where the object is. */
    private fun PendingOutline.offset(eye: Point3d, object3d: List<Point3d> = sheet): Double {
        val seen = rays(eye, corners)
        return rays(eye, object3d).maxOf { ray -> seen.minOf { MeshGeometry.distance(it, ray) } }
    }

    @Test fun staysOnTheObjectWhileTheCameraMovesEvenWithoutKnowingTheDistance() {
        val outline = PendingOutline()
        for (step in 0..8) {
            val eye = Point3d(-.1 + step * .025, .5, .1)
            outline.observe(eye, rays(eye), 1.0, 1000L + step * 200)
            assertTrue(outline.offset(eye) < .02)
        }
        // Between two images only the difference between the real and the assumed distance is left.
        assertTrue(outline.offset(Point3d(.11, .5, .1)) < .035)
    }

    @Test fun cornersMoveLessThanTheContour() {
        val outline = PendingOutline()
        val eye = Point3d(0.0, .5, .1)
        outline.observe(eye, rays(eye), .5, 1000)
        val shaken = sheet.mapIndexed { index, point -> if (index == 1) point.copy(x = point.x + .012) else point }
        outline.observe(eye, rays(eye, shaken), .5, 1200)
        assertTrue(outline.offset(eye) < .014)
        outline.observe(eye, rays(eye), .5, 1400)
        assertTrue(outline.offset(eye) < .009)
    }

    @Test fun anotherOutlineNeedsToAppearTwice() {
        val outline = PendingOutline()
        val eye = Point3d(0.0, .5, .1)
        outline.observe(eye, rays(eye), .5, 1000)
        val drawing = sheet.map { Point3d(it.x * .4, 0.0, it.z * .4) }
        outline.observe(eye, rays(eye, drawing), .5, 1200)
        assertTrue(outline.offset(eye) < .001)
        outline.observe(eye, rays(eye), .5, 1400)
        assertTrue(outline.offset(eye) < .001)
        repeat(2) { outline.observe(eye, rays(eye, drawing), .5, 1600L + it * 200) }
        assertTrue(outline.offset(eye, drawing) < .001)
    }

    @Test fun disappearsAfterAMoment() {
        val outline = PendingOutline()
        val eye = Point3d(0.0, .5, .1)
        outline.observe(eye, rays(eye), .5, 1000)
        outline.miss(2000)
        assertEquals(4, outline.corners.size)
        outline.miss(2600)
        assertEquals(0, outline.corners.size)
    }
}
