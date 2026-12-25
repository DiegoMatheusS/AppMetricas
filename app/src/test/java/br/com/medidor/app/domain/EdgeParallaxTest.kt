package br.com.medidor.app.domain

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeParallaxTest {
    private val a = Point3d(-.1, .02, -.8)
    private val b = Point3d(.2, .03, -.9)

    private fun see(eye: Point3d, a: Point3d = this.a, b: Point3d = this.b, random: Random? = null, tips: Boolean = false): EdgeSight {
        fun off() = random?.let { (it.nextDouble() - .5) * .001 } ?: 0.0
        fun ray(p: Point3d) = checkNotNull(unit(plus(minus(p, eye), Point3d(off(), off(), off()))))
        return EdgeSight(eye, ray(a), ray(b), .0008, tipA = tips, tipB = tips)
    }

    private fun distances(sights: List<EdgeSight>) = checkNotNull(EdgeParallax.locate(sights)).let { it.a.distance to it.b.distance }

    @Test fun movementAcrossTheEdgeTellsWhereItIs() {
        val random = Random(2)
        val eyes = (0..9).map { Point3d(.004 * it, .02 * it, 0.0) }
        val (first, last) = distances(eyes.map { see(it, random = random) })
        assertEquals(MeshGeometry.distance(eyes.last(), a), first, .01)
        assertEquals(MeshGeometry.distance(eyes.last(), b), last, .01)
    }

    @Test fun movementAlongTheEdgeNeedsItsCorners() {
        val along = checkNotNull(unit(minus(b, a)))
        val eyes = (0..9).map { times(along, .02 * it) }
        assertNull(EdgeParallax.locate(eyes.map { see(it) }))
        val (first, last) = distances(eyes.map { see(it, tips = true) })
        assertEquals(MeshGeometry.distance(eyes.last(), a), first, .01)
        assertEquals(MeshGeometry.distance(eyes.last(), b), last, .01)
    }

    @Test fun aNeighbourTakenForTheEdgeOnceIsLeftOut() {
        val eyes = (0..9).map { Point3d(0.0, .02 * it, 0.0) }
        val sights = eyes.mapIndexed { index, eye ->
            if (index == 4) see(eye, plus(a, Point3d(0.0, .05, 0.0)), plus(b, Point3d(0.0, .05, 0.0))) else see(eye)
        }
        assertEquals(MeshGeometry.distance(eyes.last(), a), distances(sights).first, .01)
    }

    @Test fun aCameraInOnePlaceSaysNothing() {
        assertNull(EdgeParallax.locate(List(10) { see(Point3d(0.0, 0.0, 0.0)) }))
        assertNull(EdgeParallax.locate(List(3) { see(Point3d(0.0, .05 * it, 0.0)) }))
        assertNotNull(EdgeParallax.locate(List(4) { see(Point3d(0.0, .05 * it, 0.0)) }))
    }

    @Test fun lessMovementIsLessCertain() {
        fun error(step: Double) = checkNotNull(EdgeParallax.locate(List(10) { see(Point3d(0.0, step * it, 0.0)) })).a.relative
        assertTrue(error(.004) > error(.02) * 2)
    }
}
