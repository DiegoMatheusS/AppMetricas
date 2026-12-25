package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeShapeTest {
    private fun piece(id: Int, a: Point3d, b: Point3d, openA: Boolean = false, openB: Boolean = false, teeB: Boolean = false,
        seen: ClosedFloatingPointRange<Double>? = null): EdgeShape.Piece {
        val length = MeshGeometry.distance(a, b)
        return EdgeShape.Piece(id, a, checkNotNull(unit(minus(b, a))), 0.0, length, openA, openB, false, teeB,
            (seen?.start ?: 0.0) * length, (seen?.endInclusive ?: 1.0) * length, .01, true, .6)
    }
    private fun at(x: Double, y: Double, z: Double = 0.0) = Point3d(x, y, z)

    @Test fun twoEdgesShareTheirCorner() {
        val (first, second) = EdgeShape.close(listOf(piece(1, at(.004, 0.0), at(.3, 0.0)), piece(2, at(0.0, .005), at(0.0, .2))))
        assertEquals(.3, first.length, 1e-9)
        assertEquals(.2, second.length, 1e-9)
        assertEquals(0.0, MeshGeometry.distance(first.a, second.a), 1e-9)
    }

    @Test fun jointsAreMeasuredFromCrossingToCrossing() {
        val lines = (0..3).flatMap { listOf(piece(it, at(.2 * it, 0.0), at(.2 * it, .6)), piece(10 + it, at(0.0, .2 * it), at(.6, .2 * it))) }
        val edges = EdgeShape.close(lines)
        // The joints only end on the four sides of the floor, so these stay in one piece.
        assertEquals(4, edges.count { Math.abs(it.length - .6) < 1e-9 })
        assertEquals(12, edges.count { Math.abs(it.length - .2) < 1e-9 })
        assertEquals("Cada parte tem o seu número", 16, edges.map { it.id }.toSet().size)
    }

    @Test fun anEdgeThatOnlyEndsOnAnotherDoesNotDivideIt() {
        val edges = EdgeShape.close(listOf(piece(1, at(0.0, 0.0), at(.6, 0.0)), piece(2, at(.3, .003), at(.3, .4))))
        assertEquals(listOf(.6, .4), edges.map { Math.round(it.length * 1000) / 1000.0 })
    }

    @Test fun linesThatOnlyCrossInTheImageStayAsTheyAre() {
        val edges = EdgeShape.close(listOf(piece(1, at(0.0, 0.0), at(.6, 0.0)), piece(2, at(.3, -.3, .1), at(.3, .3, .1))))
        assertEquals(2, edges.size)
    }

    @Test fun whatEndsOnSomethingInFrontGoesOnBehindIt() {
        val near = piece(1, at(-.3, .4, .2), at(.3, .4, .2))
        val far = piece(2, at(0.0, 0.0), at(0.0, .4), teeB = true)
        assertFalse(EdgeShape.close(listOf(near, far)).last().whole)
        // The same end on an edge that is really there is the end.
        val touching = piece(1, at(-.3, .4), at(.3, .4))
        assertTrue(EdgeShape.close(listOf(touching, far)).last().whole)
    }

    @Test fun aHiddenPartIsNotDrawn() {
        val joints = listOf(piece(1, at(0.0, 0.0), at(.6, 0.0), seen = 0.0..0.4), piece(2, at(.3, -.3), at(.3, .3)))
        val along = EdgeShape.close(joints).filter { it.a.y == 0.0 && it.b.y == 0.0 }
        assertEquals("A segunda metade está escondida", 1, along.size)
        assertEquals(.24, MeshGeometry.distance(along[0].seenA, along[0].seenB), 1e-9)
    }
}
