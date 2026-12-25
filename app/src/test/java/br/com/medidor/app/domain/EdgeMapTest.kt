package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeMapTest {
    private val floor = EdgeMap.Surface(SurfacePlane(Point3d(0.0, 0.0, 0.0), Point3d(0.0, 1.0, 0.0))) { true }

    private fun walked(cameras: List<TiledRoom.Camera>, surfaces: List<EdgeMap.Surface> = emptyList(), points: List<Point3d> = emptyList()): EdgeMap {
        val random = Random(5)
        return EdgeMap().apply {
            cameras.forEachIndexed { index, camera -> observe(camera.view, camera.proposals(random), surfaces, points, index * 200L) }
        }
    }

    private fun real(edge: EdgeMap.Edge, cameras: List<TiledRoom.Camera>) = TiledRoom.real(edge, cameras.last().eye)

    private fun boxEdges(map: EdgeMap, cameras: List<TiledRoom.Camera>) =
        map.edges.filter { it.firm && it.whole && real(it, cameras)?.onBox == true }

    private fun assertBox(map: EdgeMap, cameras: List<TiledRoom.Camera>, part: Double) {
        val box = boxEdges(map, cameras)
        // The camera sees the front and the top of the box: seven edges.
        assertEquals("Arestas da caixa: ${box.map { it.length }}", 7, box.size)
        for (edge in box) {
            val length = checkNotNull(real(edge, cameras)).length
            assertEquals(length, edge.length, length * part)
        }
    }

    @Test fun allTheEdgesOfTheBoxInViewAreMeasured() {
        val cameras = TiledRoom.walk(.3, 14)
        assertBox(walked(cameras), cameras, .03)
    }

    @Test fun theFloorIsMeasuredFromJointToJoint() {
        val cameras = TiledRoom.walk(.3, 14)
        val map = walked(cameras, listOf(floor))
        val tiles = map.edges.filter { edge ->
            // The last row of tiles is cut by the end of the floor.
            edge.firm && edge.whole && real(edge, cameras)?.onBox == false && listOf(edge.a, edge.b).all { max(abs(it.x), abs(it.z)) < 1 }
        }.map { it.length }
        assertTrue("Peças: $tiles", tiles.size >= 15)
        // Either border of a joint may be the one that is seen.
        val exact = tiles.count { abs(it - (it / TiledRoom.TILE).roundToInt() * TiledRoom.TILE) < 2 * TiledRoom.JOINT + .012 && it > .15 }
        assertTrue("Peças: $tiles", exact >= tiles.size * .85)
        assertBox(map, cameras, .03)
    }

    @Test fun nothingIsDrawnWhereThereIsNoEdge() {
        val cameras = TiledRoom.walk(.3, 14)
        val map = walked(cameras)
        assertTrue(map.edges.size >= 15)
        for (edge in map.edges) {
            assertTrue("Sem aresta de verdade: ${edge.a} ${edge.b}", real(edge, cameras) != null)
            val covered = (1..19).count { cameras.last().covered(plus(edge.seenA, times(minus(edge.seenB, edge.seenA), it / 20.0))) }
            assertTrue("Desenhada por cima da caixa em $covered de 19 lugares: ${edge.seenA} ${edge.seenB}", covered <= 2)
        }
    }

    @Test fun aJointThatGoesOnBehindTheBoxIsNotCalledWhole() {
        val cameras = TiledRoom.walk(.3, 14)
        val hidden = walked(cameras, listOf(floor)).edges.filter { edge ->
            val end = if (edge.a.z > edge.b.z) edge.a else edge.b
            real(edge, cameras)?.onBox == false && abs(end.x) < .12 && abs(edge.a.x - edge.b.x) < .01 && end.z in -.45..-.38
        }
        assertTrue(hidden.isNotEmpty())
        for (edge in hidden) assertFalse("${edge.a} ${edge.b}", edge.whole)
    }

    @Test fun aCameraThatStandsStillOnlyRecognizesTheEdges() {
        val camera = TiledRoom.walk(.3, 3)[1]
        val map = walked(List(8) { camera })
        assertTrue(map.edges.isEmpty())
        assertTrue(map.hints.size >= 10)
    }

    @Test fun aSurfaceInTheWrongPlaceChangesNothing() {
        // The phone took the floor for something 12 cm above it.
        val wrong = EdgeMap.Surface(SurfacePlane(Point3d(0.0, .12, 0.0), Point3d(0.0, 1.0, 0.0))) { true }
        val cameras = TiledRoom.walk(.3, 14)
        assertBox(walked(cameras, listOf(wrong)), cameras, .03)
    }

    @Test fun fastStepsAreFollowedWithTheHelpOfKnownPoints() {
        // Each step moves the box more in the image than the distance between two of the lines there.
        val points = listOf(Point3d(.3, 0.0, .2), Point3d(-.3, 0.0, .2), Point3d(0.0, .15, 0.0), Point3d(.1, .15, .05), Point3d(-.1, 0.0, .3), Point3d(.4, 0.0, -.2))
        val cameras = TiledRoom.walk(.5, 12)
        assertBox(walked(cameras, points = points), cameras, .08)
    }

    @Test fun whatWasSeenIsForgottenAfterAReset() {
        val map = walked(TiledRoom.walk(.3, 14))
        map.reset()
        assertTrue(map.edges.isEmpty() && map.hints.isEmpty())
    }
}
