package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeReadoutTest {
    private fun edge(id: Int, a: Point3d, b: Point3d, error: Double = .01, open: Boolean = false, firm: Boolean = true) =
        EdgeMap.Edge(id, a, b, error, openA = false, openB = open, firm = firm)
    private fun flat(id: Int, length: Double, error: Double = .01) = edge(id, Point3d(0.0, 0.0, 0.0), Point3d(length, 0.0, 0.0), error)

    @Test fun theSizesOfABoxAreItsThreeDirections() {
        val box = TiledRoom.edges.filter { it.onBox }.mapIndexed { index, it -> edge(index, it.a, it.b) }
        val sizes = EdgeReadout.sizes(box)
        assertEquals(3, sizes.size)
        for ((expected, size) in listOf(.3, .2, .15).zip(sizes)) assertEquals(expected, size, 1e-9)
    }

    @Test fun ofTheSidesOfTheSameLengthTheMostCertainCounts() {
        assertEquals(listOf(.299), EdgeReadout.sizes(listOf(flat(1, .305, .03), flat(2, .299, .005), flat(3, .1, .001))))
    }

    @Test fun onlyWholeAndFirmEdgesGiveASize() {
        val start = Point3d(0.0, 0.0, 0.0)
        val end = Point3d(.5, 0.0, 0.0)
        assertTrue(EdgeReadout.sizes(listOf(edge(1, start, end, open = true), edge(2, start, end, firm = false))).isEmpty())
    }
}
