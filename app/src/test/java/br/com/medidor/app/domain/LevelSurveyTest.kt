package br.com.medidor.app.domain

import java.util.Random
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Simulated walks: the camera looks at simple scenes and reads distances with 1% of noise. */
class LevelSurveyTest {
    /** Horizontal rectangle centred at [x], [z]. */
    private class Slab(val y: Double, val x: Double, val z: Double, val width: Double, val depth: Double)

    private val random = Random(7)
    private val floor = Slab(0.0, 0.0, 0.0, 20.0, 20.0)
    private val target = Point3d(0.0, .9, 0.0)

    /** Points seen from [eye] looking at [aim], as a grid over a phone held upright. */
    private fun view(scene: List<Slab>, eye: Point3d, aim: Point3d): List<Point3d> {
        fun unit(p: Point3d) = sqrt(p.x * p.x + p.y * p.y + p.z * p.z).let { Point3d(p.x / it, p.y / it, p.z / it) }
        val ahead = unit(Point3d(aim.x - eye.x, aim.y - eye.y, aim.z - eye.z))
        val right = unit(Point3d(-ahead.z, 0.0, ahead.x))
        val up = Point3d(right.y * ahead.z - right.z * ahead.y, right.z * ahead.x - right.x * ahead.z,
            right.x * ahead.y - right.y * ahead.x)
        return (-6..6).flatMap { row -> (-4..4).mapNotNull { column ->
            val a = column * .08
            val b = row * .09
            val ray = Point3d(ahead.x + a * right.x + b * up.x, ahead.y + a * right.y + b * up.y, ahead.z + a * right.z + b * up.z)
            scene.mapNotNull { slab ->
                val travel = (slab.y - eye.y) / ray.y
                val x = eye.x + ray.x * travel
                val z = eye.z + ray.z * travel
                travel.takeIf { it > 0 && x in slab.x - slab.width / 2..slab.x + slab.width / 2 &&
                    z in slab.z - slab.depth / 2..slab.z + slab.depth / 2 }
            }.minOrNull()?.let { it * (1 + random.nextGaussian() * .01) }
                ?.let { Point3d(eye.x + ray.x * it, eye.y + ray.y * it, eye.z + ray.z * it) }
        } }
    }

    private fun walk(scene: List<Slab>, aim: Point3d, height: Double = 1.4, away: Double = 1.1, step: Double = .05) =
        LevelSurvey().apply {
            repeat(12) { i ->
                val eye = Point3d(i * step, height, away)
                add(eye, view(scene, eye, aim))
            }
        }

    @Test fun ignoresPlanesThatNoPointConfirms() {
        val survey = walk(listOf(floor), Point3d(0.0, 0.0, 0.0))
        assertEquals(1, survey.floor(listOf(-.45, 0.0, .55)))
        assertNull(survey.floor(listOf(-.45, .55)))
        assertNull(survey.floor(emptyList()))
    }

    @Test fun choosesTheFloorBesideATable() {
        val survey = walk(listOf(Slab(.72, .5, .3, 1.0, .7), floor), Point3d(0.0, 0.0, 0.0))
        assertEquals(1, survey.floor(listOf(.72, 0.0)))
    }

    @Test fun bedThatFillsMostOfTheRoomIsNotTheFloor() {
        val bed = Slab(.55, 0.0, -1.1, 1.8, 2.0)
        for (aim in listOf(Point3d(-1.2, 0.0, -.5), Point3d(0.0, 0.0, .1), Point3d(0.0, .55, -.6))) {
            val survey = walk(listOf(bed, floor), aim)
            assertEquals("Mira em $aim", 1, survey.floor(listOf(.55, 0.0)))
        }
    }

    @Test fun choosesTheBestKnownPieceOfTheFloor() {
        val survey = walk(listOf(floor), Point3d(0.0, 0.0, 0.0))
        assertEquals(1, survey.floor(listOf(-.025, .002)))
    }

    @Test fun standingStillConfirmsNothing() {
        assertNull(walk(listOf(floor), Point3d(0.0, 0.0, 0.0), step = .001).floor(listOf(0.0)))
    }

    @Test fun findsAPlainTableThatArcoreMissed() {
        val scene = listOf(Slab(.95, 0.0, 0.0, .3, .2), Slab(.75, 0.0, 0.0, 1.2, .8), floor)
        val base = walk(scene, target).base(target, listOf(0.0))
        assertNotNull(base)
        assertNull(base!!.support)
        assertEquals(.75, base.height, .01)
    }

    @Test fun prefersTheTrackedPlaneUnderTheObject() {
        val scene = listOf(Slab(.95, 0.0, 0.0, .3, .2), Slab(.75, 0.0, 0.0, 1.2, .8), floor)
        val base = walk(scene, target).base(target, listOf(0.0, .752))!!
        assertEquals(1, base.support)
        assertEquals(.752, base.height, 1e-9)
    }

    @Test fun seatOfAChairIsNotItsBase() {
        val back = Point3d(0.0, .75, -.2)
        val survey = walk(listOf(Slab(.45, 0.0, 0.0, .4, .4), floor), back, away = 1.5)
        assertEquals(0, survey.base(back, listOf(0.0))!!.support)
    }

    @Test fun seatOfASofaIsNotItsBase() {
        val back = Point3d(0.0, .65, -.3)
        val survey = walk(listOf(Slab(.45, 0.0, 0.0, 1.8, .6), floor), back, away = 1.8)
        assertEquals(0, survey.base(back, listOf(0.0))!!.support)
    }

    @Test fun knowsNoBaseWithoutPoints() {
        assertNull(LevelSurvey().base(target, listOf(0.0)))
        assertNull(walk(listOf(floor), Point3d(3.0, 0.0, 0.0)).base(Point3d(-3.0, .4, 0.0), listOf(0.0)))
    }
}
