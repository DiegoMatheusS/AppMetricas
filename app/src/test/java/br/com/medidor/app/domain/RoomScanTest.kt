package br.com.medidor.app.domain

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomScanTest {
    private val floor = -1.5
    private val rectangle = listOf(RoomPoint(0.0, 0.0), RoomPoint(4.0, 0.0), RoomPoint(4.0, 3.0), RoomPoint(0.0, 3.0))
    private val lShape = listOf(RoomPoint(0.0, 0.0), RoomPoint(5.0, 0.0), RoomPoint(5.0, 2.0),
        RoomPoint(2.0, 2.0), RoomPoint(2.0, 4.0), RoomPoint(0.0, 4.0))

    private fun aim(from: Point3d, to: Point3d) = AimRay(from, Point3d(to.x - from.x, to.y - from.y, to.z - from.z))
    private val eye = Point3d(2.0, 0.0, 1.5)

    @Test fun measuresRectangleInBothDirections() {
        for (corners in listOf(rectangle, rectangle.reversed())) {
            val room = RoomShape(corners, 2.7)
            assertEquals(12.0, room.floorArea, 1e-9)
            assertEquals(14.0, room.perimeter, 1e-9)
            assertEquals(37.8, room.wallArea, 1e-9)
            assertEquals(32.4, room.volume, 1e-9)
        }
    }

    @Test fun measuresRoomWithInnerCorner() {
        val room = RoomShape(lShape, 2.5)
        assertEquals(14.0, room.floorArea, 1e-9)
        assertEquals(18.0, room.perimeter, 1e-9)
        assertEquals(listOf(5.0, 2.0, 3.0, 2.0, 2.0, 4.0), room.wallLengths)
    }

    @Test fun rejectsInvalidRooms() {
        assertThrows(IllegalArgumentException::class.java) { RoomShape(rectangle.take(2), 2.7) }
        assertThrows(IllegalArgumentException::class.java) { RoomShape(rectangle, .5) }
        assertThrows(IllegalArgumentException::class.java) {
            RoomShape(listOf(RoomPoint(0.0, 0.0), RoomPoint(1.0, 0.0), RoomPoint(2.0, 0.0)), 2.7)
        }
    }

    @Test fun showsOnlyInnerFacesTurnedToTheViewer() {
        for (corners in listOf(rectangle, rectangle.reversed())) {
            val room = RoomShape(corners, 2.7)
            // Seen from +Z, the wall at Z = 0 shows its inner face and the one at Z = 3 does not.
            val back = room.walls.single { it.first.z == 0.0 && it.second.z == 0.0 }
            val front = room.walls.single { it.first.z == 3.0 && it.second.z == 3.0 }
            assertTrue(room.innerFaceVisible(back, 0.0, 1.0))
            assertFalse(room.innerFaceVisible(front, 0.0, 1.0))
        }
    }

    @Test fun findsFloorCornerUnderTheAim() {
        val found = RoomAim.corner(aim(eye, Point3d(4.0, floor, 3.0)), floor, null)!!
        assertEquals(4.0, found.point.x, 1e-9)
        assertEquals(3.0, found.point.z, 1e-9)
        assertFalse(found.onCeiling)
        assertFalse(found.tooFar)
    }

    @Test fun findsCornerHiddenByFurnitureThroughTheCeiling() {
        val ray = aim(eye, Point3d(4.0, 1.2, 3.0))
        assertNull(RoomAim.corner(ray, floor, null))
        val found = RoomAim.corner(ray, floor, 1.2)!!
        assertTrue(found.onCeiling)
        assertEquals(4.0, found.point.x, 1e-9)
        assertEquals(3.0, found.point.z, 1e-9)
    }

    @Test fun refusesShallowAndLevelAims() {
        assertTrue(RoomAim.corner(aim(eye, Point3d(9.0, floor, 1.5)), floor, null)!!.tooFar)
        assertNull(RoomAim.corner(aim(eye, Point3d(9.0, 0.0, 1.5)), floor, 1.2))
    }

    @Test fun measuresHeightAboveTheMarkedCorner() {
        val corner = RoomPoint(4.0, 3.0)
        assertEquals(2.7, RoomAim.heightAbove(aim(eye, Point3d(4.0, 1.2, 3.0)), corner, floor)!!, 1e-9)
        assertNull("mira para o lado", RoomAim.heightAbove(aim(eye, Point3d(2.0, 1.2, 3.0)), corner, floor))
        assertNull("mira para trás", RoomAim.heightAbove(aim(eye, Point3d(0.0, 1.2, 0.0)), corner, floor))
    }

    @Test fun closesOnlyNearTheFirstCornerOfARealRoom() {
        assertFalse(RoomPath.closes(rectangle.take(2), RoomPoint(.1, .1)))
        assertTrue(RoomPath.closes(rectangle, RoomPoint(.1, .1)))
        assertFalse(RoomPath.closes(rectangle, RoomPoint(.5, .1)))
        assertTrue(RoomPath.canClose(rectangle))
        assertTrue(RoomPath.canClose(lShape))
    }

    @Test fun refusesRepeatedCornersAndCrossingWalls() {
        assertNull(RoomPath.problem(emptyList(), RoomPoint(0.0, 0.0)))
        assertNull(RoomPath.problem(rectangle.take(3), RoomPoint(0.0, 3.0)))
        assertNotNull(RoomPath.problem(rectangle.take(2), RoomPoint(4.0, .05)))
        assertNotNull(RoomPath.problem(rectangle.take(3), RoomPoint(2.0, -1.0)))
        // The last side would cut through the second wall.
        val bow = listOf(RoomPoint(0.0, 0.0), RoomPoint(4.0, 0.0), RoomPoint(2.0, 2.0), RoomPoint(4.0, 4.0), RoomPoint(5.0, 1.0))
        assertFalse(RoomPath.canClose(bow))
    }

    @Test fun formatsRoomInBrazilianUnits() {
        assertEquals("Piso 12,0 m² · Altura 2,70 m", ScanText.summary(RoomShape(rectangle, 2.7)))
    }

    @Test fun straightenedPlanKeepsTheRoomAndLinesUpTheLongestWall() {
        val angle = .4
        val turned = RoomShape(listOf(0.0 to 0.0, 5.0 to 0.0, 5.0 to 3.0, 0.0 to 3.0).map { (x, z) ->
            RoomPoint(x * cos(angle) - z * sin(angle), x * sin(angle) + z * cos(angle))
        }, 2.6)
        val straight = turned.straightened()
        assertEquals(turned.floorArea, straight.floorArea, 1e-9)
        assertEquals(5.0, straight.corners[1].x, 1e-9)
        assertEquals(0.0, straight.corners[1].z, 1e-9)
        assertEquals(3.0, straight.corners[2].z, 1e-9)
    }

    private fun mark(room: RoomShape, to: Point3d, only: Int? = null) =
        RoomAim.wall(aim(eye, to), room.walls, floor, room.height, only)

    @Test fun twoOppositeCornersMakeADoor() {
        val room = RoomShape(rectangle, 2.7)
        // Wall 1 goes from (4, 0) to (4, 3). The first mark passes 4 cm below the floor.
        val first = mark(room, Point3d(4.0, floor - .04, .5))!!
        val second = mark(room, Point3d(4.0, floor + 2.1, 1.3), first.wall)!!
        assertEquals(1, first.wall)
        val door = RoomOpening.between(first.wall, first.point, second.point)
        assertEquals(OpeningType.DOOR, door.type)
        assertEquals(.5, door.start, 1e-9)
        assertEquals(.8, door.width, 1e-9)
        assertEquals(0.0, door.sill, 1e-9)
        assertEquals(2.1, door.height, 1e-9)
        assertEquals("Porta: 80 cm × 2,10 m", ScanText.summary(door))
    }

    @Test fun openingAboveTheFloorIsAWindowInAnyOrderOfTheMarks() {
        val low = WallPoint(1.0, 1.1)
        val high = WallPoint(2.2, 2.1)
        for ((a, b) in listOf(low to high, high to low, WallPoint(1.0, 2.1) to WallPoint(2.2, 1.1))) {
            val window = RoomOpening.between(0, a, b)
            assertEquals(OpeningType.WINDOW, window.type)
            assertEquals(1.1, window.sill, 1e-9)
            assertEquals(1.0, window.height, 1e-9)
            assertEquals(1.2, window.width, 1e-9)
        }
    }

    @Test fun aimsAtTheNearestWallAndRefusesAnObliqueOne() {
        val room = RoomShape(lShape, 2.7)
        val from = Point3d(4.5, 0.0, 1.0)
        fun wall(to: Point3d) = RoomAim.wall(aim(from, to), room.walls, floor, room.height)
        // The wall of the notch hides the one behind it.
        assertEquals(2, wall(Point3d(4.0, 0.0, 2.0))!!.wall)
        assertFalse(wall(Point3d(4.0, 0.0, 2.0))!!.oblique)
        assertTrue(wall(Point3d(.3, 0.0, 0.0))!!.oblique)
        assertNull(wall(Point3d(4.6, floor, 1.0)))
        assertNull(RoomAim.wall(AimRay(from, Point3d(0.0, -1.0, 0.0)), room.walls, floor, room.height))
    }

    @Test fun openingsAreDiscountedFromTheWalls() {
        val door = RoomOpening(0, OpeningType.DOOR, .5, .8, 0.0, 2.1)
        val window = RoomOpening(2, OpeningType.WINDOW, 1.0, 1.5, 1.0, 1.0)
        val room = RoomShape(rectangle, 2.7, listOf(door, window))
        assertEquals(37.8 - 1.68 - 1.5, room.wallArea, 1e-9)
        assertEquals("1 porta e 1 janela", ScanText.count(room.openings))
        assertEquals("2 janelas", ScanText.count(listOf(window, window)))
        assertNull(ScanText.count(emptyList()))
        assertEquals(RoomPoint(3.0, 3.0) to RoomPoint(1.5, 3.0), room.ends(window))
        assertEquals(room.openings, room.straightened().openings)
        assertThrows(IllegalArgumentException::class.java) { RoomShape(rectangle, 2.7, listOf(door.copy(start = 3.5))) }
        assertThrows(IllegalArgumentException::class.java) { RoomShape(rectangle, 2.0, listOf(door)) }
        assertThrows(IllegalArgumentException::class.java) { RoomShape(rectangle, 2.7, listOf(door.copy(wall = 4))) }
        assertEquals(2.9, door.copy(start = 3.5).within(3.7, 2.7).start, 1e-9)
    }

    @Test fun openingsNeedSizeAndCannotOverlap() {
        val window = RoomOpening(0, OpeningType.WINDOW, 1.0, 1.0, 1.0, 1.0)
        assertNull(RoomOpening.problem(emptyList(), window))
        assertNotNull(RoomOpening.problem(emptyList(), window.copy(width = .1)))
        assertNotNull(RoomOpening.problem(listOf(window), window.copy(start = 1.5)))
        assertNull(RoomOpening.problem(listOf(window), window.copy(start = 2.0)))
        assertNull(RoomOpening.problem(listOf(window), window.copy(wall = 1)))
    }

    private fun step(from: Point3d, to: Point3d, draft: RoomDraft) = RoomGuide.step(aim(from, to), draft, floor)

    @Test fun guideLeadsFromTheFirstCornerToTheOpenings() {
        val none = RoomDraft(emptyList(), null, closed = false)
        assertEquals(RoomAction.CORNER, step(eye, Point3d(0.0, floor, 0.0), none).action)
        assertTrue(step(eye, Point3d(0.0, floor, 0.0), none).valid)
        val first = RoomDraft(rectangle.take(1), null, closed = false)
        val ceiling = step(eye, Point3d(0.0, floor + 2.7, 0.0), first)
        assertEquals(RoomAction.CEILING, ceiling.action)
        assertEquals(floor + 2.7, ceiling.target!!.y, 1e-9)
        val back = step(eye, Point3d(.1, floor, .1), RoomDraft(rectangle, 2.7, closed = false))
        assertEquals(RoomAction.CLOSE, back.action)
        assertTrue(back.valid)
        val closed = RoomDraft(rectangle, 2.7, closed = true)
        val start = step(eye, Point3d(4.0, floor, .5), closed)
        assertEquals(RoomAction.OPENING, start.action)
        assertNull(start.opening)
        val point = RoomGuide.onWall(closed.room!!.walls[start.wall!!], start.target!!, floor)
        val marking = RoomDraft(rectangle, 2.7, closed = true, openingStart = start.wall!! to point)
        assertFalse(step(eye, Point3d(4.0, floor + .1, .55), marking).valid)
        val door = step(eye, Point3d(4.0, floor + 2.1, 1.3), marking)
        assertTrue(door.valid)
        assertEquals("Porta: 80 cm × 2,10 m", ScanText.summary(door.opening!!))
    }

    /** The ray goes through the furniture: only the floor and the ceiling count. */
    @Test fun cornerHiddenByFurnitureIsMarkedOnTheCeiling() {
        val draft = RoomDraft(rectangle.take(2), 2.7, closed = false)
        val hidden = step(eye, Point3d(4.0, floor + 2.7, 3.0), draft)
        assertTrue(hidden.valid)
        assertEquals(4.0, hidden.target!!.x, 1e-9)
        assertEquals(floor, hidden.target!!.y, 1e-9)
        assertEquals(3.0, hidden.target!!.z, 1e-9)
        assertEquals(90, RoomPath.angle(draft.corners, RoomPoint(4.0, 3.0)))
        assertEquals(45, RoomPath.angle(draft.corners, RoomPoint(1.0, 3.0)))
        assertNull(RoomPath.angle(rectangle.take(1), RoomPoint(4.0, 0.0)))
    }

    @Test fun openingsFollowCornersThatWereCorrected() {
        val door = RoomOpening(1, OpeningType.DOOR, 2.2, .8, 0.0, 2.1)
        val corrected = rectangle.map { RoomPoint(it.x, it.z * .98) }
        val room = RoomDraft(corrected, 2.7, closed = true, openings = listOf(door)).room!!
        assertEquals(2.94 - .8, room.openings.single().start, 1e-9)
    }
}
