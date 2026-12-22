package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class WallEditingTest {
    private val width = 1000
    private val height = 2000

    private fun at(x: Number, y: Number) = PlanPoint(x.toFloat() / width, y.toFloat() / height)
    private fun wall(ax: Number, ay: Number, bx: Number, by: Number) = PlanWall(at(ax, ay), at(bx, by))

    /** 100 pixels are one meter. */
    private fun floor(vararg walls: PlanWall) = PlanFloor(
        "Teste", imageWidth = width, imageHeight = height, knownMeters = 10.0,
        referenceStart = at(0, 0), referenceEnd = at(1000, 0), walls = walls.toList()
    )

    /** 5 x 4 m room drawn clockwise from the top left corner. */
    private val room = floor(wall(100, 100, 600, 100), wall(600, 100, 600, 500),
        wall(600, 500, 100, 500), wall(100, 500, 100, 100))

    private fun door(wall: Int, center: Double, width: Double = .9) =
        PlanOpening(wall, OpeningType.DOOR, center, width, 0.0, 2.1)

    private fun done(edit: WallEdit) = (edit as? WallEdit.Done)?.floor ?: throw AssertionError("Recusado: $edit")
    private fun refused(edit: WallEdit) = (edit as? WallEdit.Refused)?.reason

    private fun assertWall(ax: Number, ay: Number, bx: Number, by: Number, found: PlanWall) {
        val text = "(${found.start.x * width}, ${found.start.y * height}) a (${found.end.x * width}, ${found.end.y * height})"
        assertTrue("Esperado ($ax, $ay) a ($bx, $by), veio $text",
            hypot(found.start.x * width - ax.toDouble(), found.start.y * height - ay.toDouble()) < .5 &&
                hypot(found.end.x * width - bx.toDouble(), found.end.y * height - by.toDouble()) < .5)
    }

    private fun length(floor: PlanFloor, index: Int) = FloorPlanMath.wallLengthMeters(floor, floor.walls[index])!!

    @Test fun typedLengthKeepsTheRoomRectangular() {
        val result = done(WallEditing.setLength(room, 0, 6.25, WallEnd.START))
        assertEquals(6.25, length(result, 0), .001)
        assertWall(100, 100, 725, 100, result.walls[0])
        assertWall(725, 100, 725, 500, result.walls[1])
        assertWall(725, 500, 100, 500, result.walls[2])
        assertEquals("A parede do outro lado não se mexe", room.walls[3], result.walls[3])
        assertEquals("O canto continua sendo um ponto só", result.walls[0].end, result.walls[1].start)
        assertEquals(result.walls[1].end, result.walls[2].start)
    }

    @Test fun theFixedEndCanBeTheOtherOne() {
        val result = done(WallEditing.setLength(room, 0, 4.0, WallEnd.END))
        assertWall(200, 100, 600, 100, result.walls[0])
        assertWall(200, 500, 200, 100, result.walls[3])
        assertEquals(room.walls[1], result.walls[1])
    }

    @Test fun innerWallsStayTouchingTheWallsAroundThem() {
        val divided = room.copy(walls = room.walls + wall(300, 100, 300, 500) + wall(300, 300, 600, 300))
        val result = done(WallEditing.setLength(divided, 0, 6.0, WallEnd.START))
        assertEquals("A divisória que não toca a parede movida fica parada", divided.walls[4], result.walls[4])
        assertWall(300, 300, 700, 300, result.walls[5])
    }

    @Test fun aTriangleOnlyMovesTheCorner() {
        val triangle = floor(wall(100, 100, 500, 100), wall(500, 100, 300, 400), wall(300, 400, 100, 100))
        val result = done(WallEditing.setLength(triangle, 0, 5.0, WallEnd.START))
        assertWall(600, 100, 300, 400, result.walls[1])
        assertEquals(triangle.walls[2], result.walls[2])
    }

    @Test fun theFixedEndNeverMovesEvenWhenTheWallsLoopBackToIt() {
        // The diagonal would drag the wall that the fixed end is touching.
        val loop = floor(wall(300, 300, 600, 300), wall(600, 300, 300, 100), wall(300, 100, 300, 500))
        val result = done(WallEditing.setLength(loop, 0, 4.0, WallEnd.START))
        assertWall(300, 300, 700, 300, result.walls[0])
        assertWall(700, 300, 300, 100, result.walls[1])
        assertEquals(loop.walls[2], result.walls[2])
    }

    @Test fun impossibleLengthsAreRefused() {
        assertEquals(WallRefusal.OUTSIDE_PLAN, refused(WallEditing.setLength(room, 0, 20.0, WallEnd.START)))
        assertEquals(WallRefusal.TOO_SHORT, refused(WallEditing.setLength(room, 0, .01, WallEnd.START)))
        assertEquals(WallRefusal.TOO_SHORT, refused(WallEditing.setLength(room, 0, Double.NaN, WallEnd.START)))
        assertEquals(WallRefusal.NO_SCALE,
            refused(WallEditing.setLength(room.copy(referenceEnd = null), 0, 3.0, WallEnd.START)))
    }

    @Test fun draggingACornerTakesEveryWallThatMeetsThere() {
        val result = done(WallEditing.moveCorner(room, 0, WallEnd.END, at(650, 80)))
        assertWall(100, 100, 650, 80, result.walls[0])
        assertWall(650, 80, 600, 500, result.walls[1])
        assertEquals(room.walls[2], result.walls[2])
        assertEquals(room.walls[3], result.walls[3])
    }

    @Test fun cornersThatMissByAPixelMoveTogether() {
        val imported = floor(wall(100, 100, 600, 100), wall(601, 101, 600, 500))
        val result = done(WallEditing.moveCorner(imported, 0, WallEnd.END, at(700, 100)))
        assertEquals(result.walls[0].end, result.walls[1].start)
    }

    @Test fun anInnerWallCanBePulledAwayFromTheWallItTouches() {
        val divided = room.copy(walls = room.walls + wall(300, 100, 300, 500))
        assertWall(300, 100, 300, 400, done(WallEditing.moveCorner(divided, 4, WallEnd.END, at(300, 400))).walls[4])
    }

    @Test fun removingAWallKeepsDoorsOnTheirOwnWalls() {
        val furnished = room.copy(openings = listOf(door(0, .5), door(1, .5), door(3, .25)))
        val result = WallEditing.remove(furnished, 1)
        assertEquals(listOf(room.walls[0], room.walls[2], room.walls[3]), result.walls)
        assertEquals(listOf(door(0, .5), door(2, .25)), result.openings)
        assertEquals("Índice inexistente não altera nada", furnished, WallEditing.remove(furnished, 9))
    }

    @Test fun aDoorStaysOverTheSameSpotOfThePlan() {
        val furnished = room.copy(openings = listOf(door(0, .5), door(1, .3)))
        val result = done(WallEditing.setLength(furnished, 0, 6.25, WallEnd.START))
        assertEquals("2,5 m do canto fixo", 2.5, result.openings[0].centerFraction * 6.25, .001)
        assertEquals("Parede deslocada leva a porta junto", .3, result.openings[1].centerFraction, .001)
        val shorter = done(WallEditing.setLength(furnished, 0, 2.6, WallEnd.START))
        assertEquals("Encosta no canto em vez de passar dele", 2.6 - .45, shorter.openings[0].centerFraction * 2.6, .001)
    }

    @Test fun anEditThatWouldLoseADoorIsRefused() {
        val furnished = room.copy(openings = listOf(door(0, .5)))
        assertEquals(WallRefusal.OPENING_DOES_NOT_FIT,
            refused(WallEditing.setLength(furnished, 0, .8, WallEnd.START)))
        val two = room.copy(openings = listOf(door(0, .2), door(0, .8)))
        assertEquals("Portas não podem se sobrepor", WallRefusal.OPENING_DOES_NOT_FIT,
            refused(WallEditing.setLength(two, 0, 1.5, WallEnd.START)))
    }

    @Test fun newWallsAreCheckedBeforeTheyAreAdded() {
        assertEquals(5, done(WallEditing.add(room, wall(300, 100, 300, 500))).walls.size)
        assertEquals(WallRefusal.TOO_SHORT, refused(WallEditing.add(room, wall(300, 100, 302, 100))))
        assertEquals(WallRefusal.DUPLICATED, refused(WallEditing.add(room, wall(600, 100, 100, 100))))
        assertEquals("Por cima de um trecho", WallRefusal.DUPLICATED,
            refused(WallEditing.add(room, wall(100, 100, 300, 100))))
        assertEquals("Continuação encostada é válida", 5, done(WallEditing.add(room, wall(600, 100, 900, 100))).walls.size)
        assertEquals(WallRefusal.NO_SCALE,
            refused(WallEditing.add(room.copy(referenceStart = null), wall(300, 100, 300, 500))))
        val full = room.copy(walls = List(WallEditing.MAX_WALLS) { wall(100, 600 + it, 900, 600 + it) })
        assertEquals(WallRefusal.TOO_MANY, refused(WallEditing.add(full, wall(100, 100, 900, 100))))
    }

    @Test fun aTouchSelectsTheClosestWallWithinReach() {
        assertEquals(1, WallEditing.wallAt(room, at(610, 300), 20.0))
        assertNull(WallEditing.wallAt(room, at(350, 300), 20.0))
        assertNull(WallEditing.wallAt(floor(), at(350, 300), 20.0))
    }
}
