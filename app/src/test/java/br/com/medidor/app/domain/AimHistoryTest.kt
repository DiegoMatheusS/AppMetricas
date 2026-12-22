package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class AimHistoryTest {
    private fun point(x: Double) = Point3d(x, 0.0, -1.0)

    @Test fun usesThePositionAimedBeforeTheTouchShookThePhone() {
        val history = AimHistory()
        listOf(.001, -.001, .0, .002, -.002, .0).forEachIndexed { i, x -> history.add(point(x), 1.0, 1000L + i * 33) }
        // The finger comes down at 1170 and pushes the phone aside before it is lifted at 1260.
        listOf(.006, .011, .012).forEachIndexed { i, x -> history.add(point(x), 1.0, 1198L + i * 33) }
        assertEquals(0.0, history.at(1170)!!.x, .0006)
    }

    @Test fun medianIgnoresASingleWrongDepthReading() {
        val history = AimHistory()
        listOf(1.0, 1.001, 1.015, .999, 1.0).forEachIndexed { i, z -> history.add(Point3d(0.0, 0.0, z), 1.0, 1000L + i * 33) }
        assertEquals(1.0, history.at(1140)!!.z, .0011)
    }

    @Test fun aSweepingCameraMarksTheLatestPositionInsteadOfAnAverage() {
        val history = AimHistory()
        (0..6).forEach { history.add(point(it * .05), 1.0, 1000L + it * 33) }
        assertEquals(.30, history.at(1200)!!.x, 1e-9)
    }

    @Test fun oldOrFutureReadingsAreNotUsed() {
        val history = AimHistory()
        assertNull(history.at(1000))
        history.add(point(.1), 1.0, 1000)
        assertNull(history.at(990))
        assertNull(history.at(1300))
        assertNotNull(history.at(1200))
        history.reset()
        assertNull(history.at(1200))
    }

    @Test fun invalidReadingsAreIgnored() {
        val history = AimHistory()
        history.add(point(Double.NaN), 1.0, 1000)
        history.add(point(.1), 0.0, 1033)
        assertNull(history.at(1040))
    }
}
