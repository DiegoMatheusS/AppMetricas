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
}
