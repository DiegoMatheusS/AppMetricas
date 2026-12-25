package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeReadoutTest {
    private fun edge(id: Int, a: Point3d, b: Point3d, error: Double = .01, open: Boolean = false, firm: Boolean = true) =
        EdgeMap.Edge(id, a, b, error, openA = false, openB = open, firm = firm)
    private fun flat(id: Int, length: Double, error: Double = .01) = edge(id, Point3d(0.0, 0.0, 0.0), Point3d(length, 0.0, 0.0), error)

    @Test fun smallChangesDoNotMoveTheDigits() {
        val readout = EdgeReadout()
        assertEquals(.3, readout.update(listOf(flat(1, .3))).getValue(1), 0.0)
        assertEquals(.3, readout.update(listOf(flat(1, .3012))).getValue(1), 0.0)
        val changed = readout.update(listOf(flat(1, .32))).getValue(1)
        assertTrue(changed > .3 && changed < .32)
        repeat(6) { readout.update(listOf(flat(1, .32))) }
        assertEquals(.32, readout.update(listOf(flat(1, .32))).getValue(1), .002)
    }

    @Test fun anEdgeThatComesBackStartsAgain() {
        val readout = EdgeReadout()
        readout.update(listOf(flat(1, .3)))
        readout.update(emptyList())
        assertEquals(.4, readout.update(listOf(flat(1, .4))).getValue(1), 0.0)
        readout.reset()
        assertEquals(.5, readout.update(listOf(flat(1, .5))).getValue(1), 0.0)
    }

    @Test fun theSizesOfABoxAreItsThreeDirections() {
        val box = TiledRoom.edges.filter { it.onBox }.mapIndexed { index, it -> edge(index, it.a, it.b) }
        val sizes = EdgeReadout.sizes(box) { it.length }
        assertEquals(3, sizes.size)
        for ((expected, size) in listOf(.3, .2, .15).zip(sizes)) assertEquals(expected, size, 1e-9)
    }

    @Test fun ofTheSidesOfTheSameLengthTheMostCertainCounts() {
        assertEquals(listOf(.299), EdgeReadout.sizes(listOf(flat(1, .305, .03), flat(2, .299, .005), flat(3, .1, .001))) { it.length })
    }

    @Test fun onlyWholeAndFirmEdgesGiveASize() {
        val start = Point3d(0.0, 0.0, 0.0)
        val end = Point3d(.5, 0.0, 0.0)
        assertTrue(EdgeReadout.sizes(listOf(edge(1, start, end, open = true), edge(2, start, end, firm = false))) { it.length }.isEmpty())
    }
}
