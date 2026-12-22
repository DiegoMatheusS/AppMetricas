package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class WallSnappingTest {
    private val width = 1000
    private val height = 2000

    /** Pixel coordinates of a tall image: normalized angles would be wrong here. */
    private fun at(x: Number, y: Number) = PlanPoint(x.toFloat() / width, y.toFloat() / height)

    private fun floor(vararg walls: PlanWall) = PlanFloor(
        "Teste", imageWidth = width, imageHeight = height, knownMeters = 10.0,
        referenceStart = at(0, 0), referenceEnd = at(1000, 0), walls = walls.toList()
    )

    private fun assertAt(x: Number, y: Number, found: SnappedPoint) {
        val distance = hypot(found.point.x * width - x.toDouble(), found.point.y * height - y.toDouble())
        assertTrue("Esperado ($x, $y), veio (${found.point.x * width}, ${found.point.y * height})", distance < .5)
    }

    @Test fun aTouchNearACornerIsExactlyThatCorner() {
        val corner = at(300, 400)
        val found = WallSnapping.snap(floor(PlanWall(corner, at(800, 400))), at(312, 391), 20.0)
        assertEquals(SnapKind.CORNER, found.kind)
        assertEquals("O mesmo ponto, sem arredondar", corner, found.point)
    }

    @Test fun nothingNearbyKeepsTheTouch() {
        val touch = at(500, 900)
        assertEquals(SnappedPoint(touch, SnapKind.FREE),
            WallSnapping.snap(floor(PlanWall(at(100, 100), at(800, 100))), touch, 20.0))
    }

    @Test fun almostHorizontalAndVerticalWallsBecomeStraight() {
        val horizontal = WallSnapping.snap(floor(), at(900, 530), 10.0, listOf(at(100, 500)))
        assertEquals(SnapKind.STRAIGHT, horizontal.kind)
        assertAt(900, 500, horizontal)
        assertAt(100, 1500, WallSnapping.snap(floor(), at(140, 1500), 10.0, listOf(at(100, 500))))
    }

    @Test fun aClearlyDiagonalWallStaysDiagonal() {
        assertEquals(SnapKind.FREE, WallSnapping.snap(floor(), at(900, 700), 10.0, listOf(at(100, 500))).kind)
    }

    @Test fun aWallEndsExactlyOnAnotherWall() {
        val host = PlanWall(at(600, 100), at(600, 1500))
        val found = WallSnapping.snap(floor(host), at(608, 512), 20.0, listOf(at(100, 500)))
        assertEquals(SnapKind.WALL, found.kind)
        assertAt(600, 500, found)
    }

    @Test fun theThirdWallEndsLevelWithTheFirstCorner() {
        val a = at(100, 100); val b = at(700, 100); val c = at(700, 600)
        val found = WallSnapping.snap(floor(PlanWall(a, b), PlanWall(b, c)), at(106, 611), 20.0, listOf(c))
        assertAt(100, 600, found)
        assertEquals(listOf(c, a), found.guides)
    }

    @Test fun aRotatedPlanContinuesSquareToItsOwnWalls() {
        // 3-4-5 direction, so the perpendicular from (500, 700) through (-4, 3) is exact.
        val corner = at(500, 700)
        val floor = floor(PlanWall(at(200, 300), corner))
        assertAt(300, 850, WallSnapping.snap(floor, at(303, 854), 8.0, listOf(corner)))
    }

    @Test fun aDraggedCornerSquaresBothWallsAtOnce() {
        val a = at(100, 100); val b = at(720, 130); val c = at(700, 600)
        val floor = floor(PlanWall(a, b), PlanWall(b, c))
        val found = WallEditing.snapCorner(floor, 0, WallEnd.END, at(706, 108), 20.0)
        assertAt(700, 100, found)
        assertEquals(setOf(a, c), found.guides.toSet())
    }

    @Test fun resultsNeverLeaveTheImage() {
        val found = WallSnapping.snap(floor(PlanWall(at(0, 0), at(1000, 60))), at(995, 1995), 30.0, listOf(at(1000, 60)))
        assertTrue(found.point.x in 0f..1f && found.point.y in 0f..1f)
    }
}
