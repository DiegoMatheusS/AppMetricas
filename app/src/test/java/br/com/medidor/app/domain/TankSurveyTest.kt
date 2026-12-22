package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class TankSurveyTest {
    private val eye = Point3d(0.0, 1.5, 0.0)
    private fun ray(to: Point3d) = Point3d(to.x - eye.x, to.y - eye.y, to.z - eye.z)
    private fun size(ends: List<Point3d>?) = MeshGeometry.distance(ends!![0], ends[1])

    /** Upright tank of 2 m whose front is [front] meters away; the edges are where the camera sees them. */
    private fun edges(front: Double, level: Double = 1.0): Pair<Point3d, Point3d> {
        val center = front + 1.0
        val angle = asin(1.0 / center)
        val reach = center * cos(angle)
        return ray(Point3d(-sin(angle) * reach, level, -cos(angle) * reach)) to
            ray(Point3d(sin(angle) * reach, level, -cos(angle) * reach))
    }
    private fun front(distance: Double) = (0..8).map { Point3d(0.0, .4 + it * .2, -distance) }

    @Test fun uprightDiameterIsExactWhileTheVisibleEdgesAreTooClose() {
        for (distance in listOf(1.0, 2.0, 4.0)) {
            val seen = edges(distance)
            assertEquals("a $distance m", 2.0, size(TankSurvey.uprightDiameter(eye, seen, front(distance))), 1e-6)
            val visible = 2 * hypot(seen.first.x, seen.first.z) * sin(asin(1.0 / (distance + 1)))
            assertTrue("a corda visível é menor", visible < 1.97)
        }
    }

    @Test fun aTiltedCameraDoesNotChangeTheDiameter() {
        val (left, right) = edges(2.0).let { it.first to edges(2.0, level = 1.3).second }
        assertEquals(2.0, size(TankSurvey.uprightDiameter(eye, left to right, front(2.0))), 1e-6)
    }

    @Test fun oneWrongDepthReadingDoesNotChangeTheDiameter() {
        val samples = front(2.0).mapIndexed { i, p -> if (i % 4 == 0) p.copy(z = -5.0) else p }
        assertEquals(2.0, size(TankSurvey.uprightDiameter(eye, edges(2.0), samples)), 1e-6)
    }

    @Test fun lyingTankSeenFromAnAngleKeepsItsDiameterAndLength() {
        // Axis at the height of the camera, turned by 20 degrees; radius 0.6 m and length 3 m.
        val turn = Math.toRadians(20.0)
        val axis = Point3d(cos(turn), 0.0, sin(turn))
        val towards = Point3d(sin(turn), 0.0, -cos(turn))
        fun on(along: Double, away: Double, up: Double = 0.0) =
            Point3d(axis.x * along + towards.x * away, eye.y + up, axis.z * along + towards.z * away)
        val front = (0..12).map { on(-1.2 + it * .2, 2.0) }
        val angle = asin(.6 / 2.6)
        val reach = 2.6 * cos(angle)
        val seen = ray(on(.1, reach * cos(angle), reach * sin(angle))) to ray(on(.1, reach * cos(angle), -reach * sin(angle)))
        assertEquals(1.2, size(TankSurvey.lyingDiameter(eye, seen, front)), 1e-6)
        assertEquals(3.0, size(TankSurvey.length(eye, ray(on(-1.5, 2.0)) to ray(on(1.5, 2.0)), front, 1.2)), 1e-6)
    }

    @Test fun heightUsesTheFrontOfTheTankInsteadOfDepthAtItsEdges() {
        val ends = ray(Point3d(0.0, 0.0, -2.0)) to ray(Point3d(0.0, 2.4, -2.0))
        assertEquals(2.4, size(TankSurvey.height(eye, ends, front(2.0), 2.0)), 1e-6)
    }

    @Test fun heightSeenFromAboveDiscountsTheBackRim() {
        // 1 m high: from 1.5 m the outline ends at the back of the lid, 2 m behind the front.
        val ends = ray(Point3d(0.0, 1.0, -4.0)) to ray(Point3d(0.0, 0.0, -2.0))
        assertEquals(1.0, size(TankSurvey.height(eye, ends, front(2.0), 2.0)), 1e-6)
        // A raised tank seen from below ends at the back of its base.
        val raised = ray(Point3d(0.0, 4.0, -2.0)) to ray(Point3d(0.0, 2.5, -4.0))
        assertEquals(1.5, size(TankSurvey.height(eye, raised, front(2.0), 2.0)), 1e-6)
    }

    @Test fun theDiameterLineEndsOnTheVisibleEdges() {
        val seen = edges(2.0, level = 1.2)
        val ends = TankSurvey.uprightDiameter(eye, seen, front(2.0))!!
        listOf(seen.first to ends[0], seen.second to ends[1]).forEach { (edge, end) ->
            assertEquals(edge.x / edge.z, (end.x - eye.x) / (end.z - eye.z), 1e-9)
        }
    }

    @Test fun draggingAnEndMovesItInFrontOfTheCamera() {
        val bottom = Point3d(0.0, 0.0, -2.0)
        val moved = TankSurvey.drag(eye, ray(Point3d(0.0, 2.2, -2.0)), bottom, Point3d(0.0, 2.0, -2.0))!!
        assertEquals(2.2, MeshGeometry.distance(bottom, moved), 1e-6)
        assertNull(TankSurvey.drag(eye, ray(Point3d(0.0, 2.2, 2.0)), bottom, Point3d(0.0, 2.0, -2.0)))
        assertNull(TankSurvey.drag(eye, ray(bottom), bottom, Point3d(0.0, 2.0, -2.0)))
    }

    @Test fun sphereDiameterUsesTheAngleOfItsOutline() {
        val center = Point3d(0.0, 1.5, -3.0)
        val angle = asin(1.0 / 3.0)
        val reach = 3.0 * cos(angle)
        val seen = ray(Point3d(-sin(angle) * reach, 1.5, -cos(angle) * reach)) to ray(Point3d(sin(angle) * reach, 1.5, -cos(angle) * reach))
        val near = List(5) { Point3d(0.0, center.y, center.z + 1.0) }
        assertEquals(2.0, size(TankSurvey.sphereDiameter(eye, seen, near)), 1e-6)
    }

    @Test fun missingDepthOrImpossibleViewsAreRejected() {
        assertNull(TankSurvey.uprightDiameter(eye, edges(2.0), front(2.0).take(3)))
        val scattered = front(2.0).mapIndexed { i, p -> p.copy(z = -2.0 - i * .3) }
        assertNull(TankSurvey.uprightDiameter(eye, edges(2.0), scattered))
        val same = ray(Point3d(0.0, 1.5, -2.0))
        assertNull(TankSurvey.uprightDiameter(eye, same to same, front(2.0)))
        assertNull(TankSurvey.length(eye, same to same, List(6) { Point3d(0.0, 1.5, -2.0) }, 1.0))
    }
}
