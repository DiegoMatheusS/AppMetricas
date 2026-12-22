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
}
