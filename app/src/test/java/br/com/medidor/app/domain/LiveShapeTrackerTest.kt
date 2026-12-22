package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class LiveShapeTrackerTest {
    private val book = listOf(Point3d(0.0,0.0,0.0), Point3d(.3,0.0,0.0), Point3d(.3,0.0,.2), Point3d(0.0,0.0,.2))
    private fun moved(points: List<Point3d>, x: Double) = points.map { it.copy(x = it.x + x) }

    @Test fun showsTheFirstOutlineImmediatelyAndOnlyLaterCallsItStable() {
        val tracker = LiveShapeTracker()
        tracker.observe(book, 1000)
        assertEquals(book, tracker.shape)
        assertFalse(tracker.stable)
        tracker.observe(book.drop(1) + book.take(1), 1250)
        tracker.observe(book.reversed(), 1500)
        assertTrue(tracker.stable)
        assertEquals(book, tracker.shape)
    }

    @Test fun valuesAreShownOnceStableAndKeptOnlyWhenManyReadingsAgree() {
        val tracker = LiveShapeTracker()
        repeat(2) { tracker.observe(book, 1000L + it * 220) }
        assertFalse(tracker.confirmed)
        tracker.observe(book, 1440)
        assertTrue(tracker.confirmed)
        assertFalse(tracker.settled)
        tracker.observe(book.map { if (it.x > 0) it.copy(x = .312) else it }, 1660)
        assertFalse(tracker.stable)
        assertTrue(tracker.confirmed)
        repeat(5) { tracker.observe(book, 1880L + it * 220) }
        assertFalse(tracker.settled)
        tracker.observe(book, 2980)
        assertTrue(tracker.settled)
        repeat(2) { tracker.observe(moved(book, 1.0), 3200L + it * 220) }
        assertFalse(tracker.confirmed)
    }

    @Test fun medianIgnoresASmallWrongCorner() {
        val tracker = LiveShapeTracker()
        repeat(4) { tracker.observe(book, 1000L + it * 250) }
        tracker.observe(book.mapIndexed { i, p -> if (i == 1) p.copy(x = .315) else p }, 2000)
        assertEquals(.3, tracker.shape!![1].x, 1e-9)
    }

    @Test fun followsAnotherObjectWithoutJumpingOnASingleOddContour() {
        val tracker = LiveShapeTracker()
        repeat(3) { tracker.observe(book, 1000L + it * 250) }
        val other = moved(book, 1.0)
        tracker.observe(other, 1750)
        assertEquals(book, tracker.shape)
        tracker.observe(book, 2000)
        tracker.observe(other, 2250)
        assertEquals(book, tracker.shape)
        tracker.observe(other, 2500)
        assertEquals(other, tracker.shape)
        assertFalse(tracker.stable)
    }

    @Test fun keepsTheLinesBrieflyWhenTheObjectIsMissedThenClearsThem() {
        val tracker = LiveShapeTracker()
        tracker.observe(book, 1000)
        tracker.miss(2000)
        assertNotNull(tracker.shape)
        tracker.miss(2600)
        assertNull(tracker.shape)
    }

    @Test fun disagreeingSidesAreShownButNotStable() {
        val tracker = LiveShapeTracker()
        listOf(.300, .310, .290, .310, .290).forEachIndexed { i, side ->
            tracker.observe(book.map { if (it.x > 0) it.copy(x = side) else it }, 1000L + i * 250)
        }
        assertEquals(.3, tracker.shape!![1].x, 1e-9)
        assertFalse(tracker.stable)
    }

    @Test fun invalidPointsNeverReplaceTheShape() {
        val tracker = LiveShapeTracker()
        tracker.observe(book, 1000)
        tracker.observe(book.map { it.copy(y = Double.NaN) }, 1250)
        assertEquals(book, tracker.shape)
    }

    @Test fun aLineKeepsItsTypicalLengthWhileItTurnsWithTheCamera() {
        val tracker = LiveShapeTracker()
        fun diameter(degrees: Double, length: Double) = Math.toRadians(degrees).let { a ->
            val x = kotlin.math.cos(a) * length / 2
            val z = kotlin.math.sin(a) * length / 2
            listOf(Point3d(-x, 1.0, -z), Point3d(x, 1.0, z))
        }
        listOf(2.0, 2.02, 1.98, 2.01, 2.0).forEachIndexed { i, length ->
            tracker.observe(diameter(i * 10.0, length).let { if (i % 2 == 0) it else it.reversed() }, 1000L + i * 250)
        }
        assertTrue(tracker.stable)
        val (a, b) = tracker.shape!!
        assertEquals(2.0, MeshGeometry.distance(a, b), 1e-9)
        assertEquals(diameter(40.0, 2.0)[1].x, b.x, 1e-9)
    }

    @Test fun spreadShowsHowMuchTheReadingsDisagree() {
        val tracker = LiveShapeTracker()
        assertEquals(0.0, tracker.spread, 0.0)
        repeat(3) { tracker.observe(book, 1000L + it * 250) }
        assertEquals(0.0, tracker.spread, 1e-9)
        tracker.reset()
        listOf(1.0, 1.02, .98, 1.02, .98).forEachIndexed { i, length ->
            tracker.observe(listOf(Point3d(0.0, 0.0, 0.0), Point3d(length, 0.0, 0.0)), 5000L + i * 250)
        }
        assertEquals(.02, tracker.spread, 1e-9)
    }

    @Test fun aLineOfAnotherSizeOrPlaceIsAnotherObject() {
        val line = listOf(Point3d(0.0, 0.0, 0.0), Point3d(1.0, 0.0, 0.0))
        for (other in listOf(line.map { it.copy(x = it.x * 1.3) }, line.map { it.copy(z = 2.0) })) {
            val tracker = LiveShapeTracker()
            repeat(3) { tracker.observe(line, 1000L + it * 250) }
            tracker.observe(other, 1750)
            assertEquals(line, tracker.shape)
            tracker.observe(other, 2000)
            assertEquals(other, tracker.shape)
            assertFalse(tracker.stable)
        }
    }
}
