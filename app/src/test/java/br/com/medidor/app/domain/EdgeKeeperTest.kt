package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeKeeperTest {
    private val floor = EdgeMap.Surface(SurfacePlane(Point3d(0.0, 0.0, 0.0), Point3d(0.0, 1.0, 0.0))) { true }

    private val seeds = listOf(1, 2, 3, 7)

    /** The model misses a third of the edges of each image and sees only a part of others. */
    private fun unsteady(camera: TiledRoom.Camera, random: Random) = camera.proposals(random).filter { random.nextDouble() > .33 }.map {
        val from = if (random.nextDouble() < .3) random.nextDouble() * .3 else 0.0
        it.copy(ax = it.ax + (it.bx - it.ax) * from, ay = it.ay + (it.by - it.ay) * from)
    }

    private class Shown(val edges: List<EdgeMap.Edge>, val hints: List<EdgeMap.Hint>)

    private fun shown(cameras: List<TiledRoom.Camera>, surfaces: List<EdgeMap.Surface> = emptyList(), step: Long = 200L, seed: Int): List<Shown> {
        val random = Random(seed)
        val map = EdgeMap()
        val keeper = EdgeKeeper()
        return cameras.mapIndexed { index, camera ->
            map.observe(camera.view, unsteady(camera, random), surfaces, emptyList(), index * step)
            keeper.update(camera.view, map.edges, map.hints, index * step)
            Shown(keeper.edges, keeper.hints)
        }
    }

    /** A hand that holds the phone still moves about a millimeter. */
    private fun still(count: Int, random: Random = Random(3)) = List(count) {
        fun shake() = (random.nextDouble() - .5) * .002
        TiledRoom.Camera(Point3d(shake(), .55 + shake(), .65 + shake()), Point3d(shake(), .05 + shake(), 0.0))
    }

    @Test fun linesWithoutALengthStayWhereTheyAreWhileThePhoneIsHeldStill() = seeds.forEach { seed ->
        val cameras = still(40)
        val all = shown(cameras, step = 450L, seed = seed)
        assertTrue(all.last().edges.isEmpty())
        val before = all[24].hints.associateBy { it.id }
        assertTrue("Linhas: ${before.size}", before.size >= 10)
        for (index in 25 until all.size) {
            val now = all[index].hints.associateBy { it.id }
            assertEquals("Imagem $index", before.keys, now.keys.intersect(before.keys))
            for ((id, line) in before) {
                val place = checkNotNull(cameras.last().view.edge(line.a, line.b))
                val other = checkNotNull(cameras.last().view.edge(now.getValue(id).a, now.getValue(id).b))
                // A joint of the floor is 5 pixels wide, and either side of it may be the one that is seen.
                val aside = max(abs(other.aside(place.ax, place.ay)), abs(other.aside(place.bx, place.by)))
                assertTrue("Imagem $index: a linha $id foi $aside para o lado, de $place para $other", aside < 6)
            }
        }
        // A line may still grow when more of its edge is recognized, but that is rare.
        fun size(line: EdgeMap.Hint) = checkNotNull(cameras.last().view.edge(line.a, line.b)).length
        val grown = all.drop(24).zipWithNext().sumOf { (old, new) ->
            old.hints.count { line -> new.hints.any { it.id == line.id && abs(size(it) - size(line)) > 8 } }
        }
        assertTrue("$grown linhas mudaram de tamanho", grown <= 2)
    }

    @Test fun aMeasuredEdgeKeepsItsLength() = seeds.forEach { seed ->
        val cameras = TiledRoom.walk(.3, 14) + TiledRoom.walk(.3, 14).reversed() + TiledRoom.walk(.3, 14)
        val all = shown(cameras, listOf(floor), seed = seed)
        val last = all.last().edges
        val box = last.filter { TiledRoom.real(it, cameras.last().eye)?.onBox == true && it.whole }
        assertTrue("Arestas da caixa: ${box.map { it.length }}", box.size >= 6)
        for (edge in box) {
            val length = checkNotNull(TiledRoom.real(edge, cameras.last().eye)).length
            assertEquals(length, edge.length, length * .05)
        }
        // From one image to the next, almost nothing that has a length changes it or goes away.
        val changes = all.zipWithNext().sumOf { (before, after) -> before.edges.count { old -> after.edges.none { it.id == old.id && it.length == old.length } } }
        val total = all.sumOf { it.edges.size }
        assertTrue("$changes mudanças em $total medidas mostradas", changes <= total * .02)
    }

    private fun flat(id: Int, length: Double, error: Double = .01, open: Boolean = false, x: Double = -.1) =
        EdgeMap.Edge(id, Point3d(x, 0.0, .1), Point3d(x + length, 0.0, .1), error, false, open, firm = true, away = .8)

    @Test fun onlyAMeasurementThatRepeatsReplacesTheFixedOne() {
        val view = still(1).single().view
        val keeper = EdgeKeeper()
        var time = 0L
        fun see(edge: EdgeMap.Edge, times: Int): Double {
            repeat(times) { time += 200; keeper.update(view, listOf(edge), emptyList(), time) }
            return keeper.edges.single().length
        }
        assertEquals(.2, see(flat(1, .2), 5), 1e-9)
        assertEquals(.2, see(flat(1, .202), 20), 1e-9)
        assertEquals(.2, see(flat(1, .23), 3), 1e-9)
        assertEquals(.2, see(flat(1, .2), 1), 1e-9)
        assertEquals("Menos certa", .2, see(flat(1, .23, error = .02), 20), 1e-9)
        assertEquals(.23, see(flat(1, .23), 6), 1e-9)
    }

    @Test fun anEdgeThatIsNotSettledHasNoLength() {
        val view = still(1).single().view
        val keeper = EdgeKeeper()
        for ((index, length) in listOf(.2, .22, .2, .24, .21).withIndex()) {
            keeper.update(view, listOf(flat(1, length)), emptyList(), index * 200L)
            assertTrue(keeper.edges.isEmpty())
        }
        assertEquals(1, keeper.hints.size)
    }

    @Test fun whatIsNoLongerInTheImageGoesAway() {
        val view = still(1).single().view
        val empty = EdgeView(view.eye, view.width, view.height, view::toward, view::place) { _, _ -> 128 }
        val keeper = EdgeKeeper()
        repeat(5) { keeper.update(view, listOf(flat(1, .2)), emptyList(), it * 200L) }
        keeper.update(empty, emptyList(), emptyList(), 1_200)
        keeper.update(empty, emptyList(), emptyList(), 2_000)
        assertEquals(1, keeper.edges.size)
        keeper.update(empty, emptyList(), emptyList(), 4_300)
        assertTrue(keeper.edges.isEmpty())
    }
}
