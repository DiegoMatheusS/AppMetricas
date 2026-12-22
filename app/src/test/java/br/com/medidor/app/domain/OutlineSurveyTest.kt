package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class OutlineSurveyTest {
    private val up = Point3d(0.0, 1.0, 0.0)
    private fun plane(height: Double) = SurfacePlane(Point3d(0.0, height, 0.0), up)

    /** Sheet of paper lying at [height], or hung on a wall. */
    private fun sheet(height: Double = 0.0) = listOf(-.1485 to -.105, .1485 to -.105, .1485 to .105, -.1485 to .105)
        .map { Point3d(it.first, height, it.second) }
    private val hung = listOf(-.1485 to -.105, .1485 to -.105, .1485 to .105, -.1485 to .105)
        .map { Point3d(it.first, 1.2 + it.second, 0.0) }

    /**
     * Follows the sheet with a hand that sways [sway] meters to each side for eight seconds, with
     * errors in the edges and in the camera position, and one wrong outline in eight.
     */
    private fun follow(
        corners: List<Point3d>, from: Point3d, sway: Double = .06, supports: List<SurfacePlane> = emptyList(),
        seed: Long = 7, reference: SurfacePlane? = null, points: (Point3d) -> Pair<List<Point3d>, List<Point3d>> = { emptyList<Point3d>() to emptyList() }
    ): List<OutlineSurvey.Placement?> {
        val random = Random(seed)
        fun shake(size: Double) = Point3d(random.nextGaussian() * size, random.nextGaussian() * size, random.nextGaussian() * size)
        val survey = OutlineSurvey()
        return List(36) { step ->
            val time = step * .22
            val eye = plus(Point3d(from.x + sway * sin(time * 1.3), from.y, from.z), shake(.001))
            var rays = corners.map { corner ->
                val ray = Point3d(corner.x - eye.x, corner.y - eye.y, corner.z - eye.z)
                val size = sqrt(ray.x * ray.x + ray.y * ray.y + ray.z * ray.z)
                plus(Point3d(ray.x / size, ray.y / size, ray.z / size), shake(.001))
            }
            if (step % 8 == 5) rays = if (step % 16 == 5) rays.drop(1) else rays.map { plus(it, Point3d(.08, .04, 0.0)) }
            val (inside, around) = points(eye)
            survey.observe(OutlineSurvey.Sighting(plus(eye, shake(.0008)), rays, supports, inside, around, reference), (time * 1000).toLong() + 1)
        }
    }

    private fun plus(a: Point3d, b: Point3d) = Point3d(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun longSide(placement: OutlineSurvey.Placement) = placement.corners.indices.maxOf {
        MeshGeometry.distance(placement.corners[it], placement.corners[(it + 1) % placement.corners.size])
    }
    /** Typical long side once the measurement settled; wrong outlines are left out by the live tracker. */
    private fun settled(placements: List<OutlineSurvey.Placement?>): Double {
        val sides = placements.takeLast(12).filterNotNull().filter { it.corners.size == 4 }.map(::longSide).sorted()
        assertTrue("sem medida", sides.size >= 6)
        return sides[sides.size / 2]
    }

    @Test fun plainSheetIsMeasuredWithoutPlanesOrDepth() {
        for (seed in 1L..8L) assertEquals("semente $seed", .297, settled(follow(sheet(), Point3d(0.0, .38, .24), seed = seed)), .012)
    }

    /** The error seen on a phone without a depth sensor: a sheet of paper measured as four meters. */
    @Test fun depthGuessedThirteenTimesTooFarIsNotBelieved() {
        val placements = follow(sheet(), Point3d(0.0, .38, .24), points = { eye ->
            (0..15).map { index ->
                val x = (index % 4) * .06 - .09
                val z = (index / 4) * .045 - .07
                Point3d(eye.x + (x - eye.x) * 13, eye.y - eye.y * 13, eye.z + (z - eye.z) * 13)
            } to emptyList()
        })
        assertTrue(placements.filterNotNull().all { longSide(it) < .4 })
        assertEquals(.297, settled(placements), .012)
    }

    @Test fun floorBehindTheTableIsNotTakenForTheTable() {
        val placements = follow(sheet(), Point3d(0.0, .38, .24), supports = listOf(plane(-.75)))
        assertTrue(placements.filterNotNull().all { longSide(it) < .4 && it.support == null })
        assertEquals(.297, settled(placements), .012)
    }

    @Test fun trackedPlaneUnderTheSheetIsUsedAsSoonAsBothAgree() {
        val placements = follow(sheet(), Point3d(0.0, .38, .24), supports = listOf(plane(-.75), plane(.001)))
        assertEquals(.297, settled(placements), .006)
        assertEquals(1, placements.last { it?.support != null }!!.support)
    }

    @Test fun topOfABoxIsNotMeasuredOnTheTable() {
        assertEquals(.297, settled(follow(sheet(.10), Point3d(0.0, .48, .24), supports = listOf(plane(0.0)))), .012)
    }

    @Test fun cardBesideTheObjectMeasuresWithAStillCamera() {
        val still = follow(sheet(), Point3d(0.0, .38, .24), sway = 0.0, supports = listOf(plane(-.75)), reference = plane(.003))
        assertNotNull(still.first())
        assertEquals(.297, settled(still), .006)
    }

    @Test fun movementCorrectsAnObjectHigherThanTheCard() {
        assertEquals(.297, settled(follow(sheet(.10), Point3d(0.0, .48, .24), reference = plane(0.0))), .012)
    }

    @Test fun sheetOnAWallIsMeasured() {
        assertEquals(.297, settled(follow(hung, Point3d(.1, 1.3, .6), sway = .1)), .015)
    }

    @Test fun nothingIsMeasuredWhileTheCameraStandsStill() {
        assertTrue(follow(sheet(), Point3d(0.0, .38, .24), sway = 0.0).all { it == null })
        assertTrue(follow(sheet(), Point3d(0.0, .38, .24), sway = 0.0, supports = listOf(plane(-.75))).all { it == null })
    }

    @Test fun pointsOnTheObjectConfirmAPlaneWithoutMoving() {
        val table = { _: Point3d -> emptyList<Point3d>() to sheet().flatMap { listOf(it, it.copy(x = it.x * 1.3)) } }
        val seen = follow(sheet(), Point3d(0.0, .38, .24), sway = 0.0, supports = listOf(plane(0.0)), points = table).first()
        assertEquals(.297, longSide(seen!!), .006)
        // The same points deny the floor.
        assertTrue(follow(sheet(), Point3d(0.0, .38, .24), sway = 0.0, supports = listOf(plane(-.75)), points = table).all { it == null })
    }

    @Test fun uncertaintyShrinksAsTheCameraMoves() {
        val errors = follow(sheet(), Point3d(0.0, .38, .24)).filterNotNull().map { it.error }
        assertTrue(errors.first() > errors.last())
        assertTrue(errors.last() < .025)
    }

    @Test fun anotherObjectStartsOver() {
        val parallax = OutlineParallax()
        fun look(corners: List<Point3d>, eye: Point3d, at: Long) =
            parallax.observe(eye, corners.map { Point3d(it.x - eye.x, it.y - eye.y, it.z - eye.z) }, at)
        repeat(8) { look(sheet(), Point3d(it * .01, .38, .24), it * 220L + 1) }
        assertEquals(0.0, parallax.locate(up)!!.center.x, .002)
        val other = sheet().map { it.copy(x = it.x + 1.0) }
        repeat(4) { look(other, Point3d(.08 + it * .01, .38, .24), 1800L + it * 220) }
        assertTrue(parallax.locate(up).let { it == null || abs(it.center.x - 1.0) < .1 })
        repeat(6) { look(other, Point3d(.12 + it * .01, .38, .24), 2700L + it * 220) }
        assertEquals(1.0, parallax.locate(up)!!.center.x, .02)
    }
}
