package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanRoomsTest {
    /** 100 pixels per meter on an image that is not square. Coordinates below are in meters. */
    private fun floor(vararg walls: PlanWall) = PlanFloor("Térreo", "a.jpg", 1000, 1600, knownMeters = 10.0,
        referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f), walls = walls.toList())
    private fun at(x: Double, y: Double) = PlanPoint((x / 10).toFloat(), (y / 16).toFloat())
    private fun wall(ax: Double, ay: Double, bx: Double, by: Double) = PlanWall(at(ax, ay), at(bx, by))
    private fun box(left: Double, top: Double, right: Double, bottom: Double) = arrayOf(
        wall(left, top, right, top), wall(right, top, right, bottom), wall(right, bottom, left, bottom), wall(left, bottom, left, top))
    private fun areas(floor: PlanFloor) = PlanRooms.find(floor).all.map { it.areaM2 }
    private fun assertAreas(floor: PlanFloor, vararg expected: Double) {
        val found = areas(floor)
        assertEquals("$found", expected.size, found.size)
        expected.toList().zip(found).forEach { (a, b) -> assertEquals(a, b, .001) }
    }

    @Test fun aRectangleHasTheAreaOfItsMeasures() {
        val room = PlanRooms.find(floor(*box(1.0, 1.0, 5.0, 4.0))).all.single()
        assertEquals(12.0, room.areaM2, .001)
        assertEquals(14.0, room.perimeterMeters, .001)
        assertEquals(setOf(0, 1, 2, 3), room.walls)
    }

    @Test fun wallsEndingInTheMiddleOfOthersDivideRooms() {
        val house = floor(*box(1.0, 1.0, 8.0, 11.0), wall(1.0, 6.0, 8.0, 6.0), wall(4.5, 6.0, 4.5, 11.0))
        assertAreas(house, 35.0, 17.5, 17.5)
        assertEquals(70.0, PlanRooms.find(house).totalM2, .001)
        assertTrue(PlanRooms.find(house).looseEnds.isEmpty())
    }

    @Test fun crossingWallsCloseRoomsWithoutSharedCorners() {
        assertAreas(floor(wall(1.0, 2.0, 9.0, 2.0), wall(1.0, 6.0, 9.0, 6.0), wall(2.0, 1.0, 2.0, 7.0), wall(8.0, 1.0, 8.0, 7.0)), 24.0)
    }

    @Test fun anLShapedAndASlantedRoomAreMeasuredExactly() {
        assertAreas(floor(wall(1.0, 1.0, 7.0, 1.0), wall(7.0, 1.0, 7.0, 3.0), wall(7.0, 3.0, 3.0, 3.0),
            wall(3.0, 3.0, 3.0, 7.0), wall(3.0, 7.0, 1.0, 7.0), wall(1.0, 7.0, 1.0, 1.0)), 20.0)
        assertAreas(floor(wall(1.0, 1.0, 5.0, 1.0), wall(5.0, 1.0, 1.0, 5.0), wall(1.0, 5.0, 1.0, 1.0)), 8.0)
    }

    @Test fun anOpenRoomIsNotMeasuredAndItsLooseEndsAreShown() {
        val open = floor(*box(1.0, 1.0, 5.0, 4.0).dropLast(1).toTypedArray())
        val rooms = PlanRooms.find(open)
        assertTrue(rooms.all.isEmpty())
        assertEquals(setOf(at(1.0, 1.0), at(1.0, 4.0)), rooms.looseEnds.toSet())
        assertTrue(PlanRooms.find(open.copy(referenceEnd = null)).looseEnds.isEmpty())
    }

    @Test fun aGapThatNobodySeesDoesNotOpenTheRoom() {
        fun withGap(meters: Double) = floor(wall(1.0, 1.0, 5.0 - meters, 1.0), *box(1.0, 1.0, 5.0, 4.0).drop(1).toTypedArray())
        assertAreas(withGap(.04), 12.0)
        assertTrue(PlanRooms.find(withGap(.04)).looseEnds.isEmpty())
        assertAreas(withGap(.2))
        assertEquals(2, PlanRooms.find(withGap(.2)).looseEnds.size)
    }

    @Test fun aWallThatStopsInsideTheRoomDoesNotChangeTheArea() {
        val rooms = PlanRooms.find(floor(*box(1.0, 1.0, 5.0, 4.0), wall(3.0, 1.0, 3.0, 2.5)))
        assertEquals(12.0, rooms.all.single().areaM2, .001)
        assertEquals(listOf(at(3.0, 2.5)), rooms.looseEnds)
    }

    @Test fun aRoomInsideAnotherIsTakenOutOfItsArea() {
        val rooms = PlanRooms.find(floor(*box(1.0, 1.0, 9.0, 9.0), *box(4.0, 4.0, 6.0, 6.0)))
        assertEquals(listOf(60.0, 4.0), rooms.all.map { Math.round(it.areaM2 * 1000) / 1000.0 })
        assertEquals(4.0, rooms.at(at(5.0, 5.0))!!.areaM2, .001)
        assertEquals(60.0, rooms.at(at(2.0, 2.0))!!.areaM2, .001)
        assertNull(rooms.at(at(9.5, 9.5)))
        val label = PlanRooms.center(floor(), rooms.all[0])
        assertTrue("O nome fica no cômodo, e não no de dentro", rooms.all[0].contains(label))
    }

    @Test fun roomsJoinedByASingleWallAreSeparate() {
        assertAreas(floor(*box(1.0, 1.0, 3.0, 3.0), *box(6.0, 1.0, 8.0, 3.0), wall(3.0, 2.0, 6.0, 2.0)), 4.0, 4.0)
    }

    @Test fun wallsDrawnWithTwoLinesAreNotRooms() {
        assertAreas(floor(*box(1.0, 1.0, 6.0, 6.0), *box(1.2, 1.2, 5.8, 5.8)), 4.6 * 4.6)
        assertAreas(floor(*box(1.0, 1.0, 6.0, 1.25)))
    }

    @Test fun repeatedAndAlmostTouchingWallsDoNotCreateFalseRooms() {
        val nearly = box(1.0, 1.0, 5.0, 4.0).toMutableList()
        nearly[1] = wall(5.01, 1.01, 5.0, 4.0)
        nearly += wall(1.0, 1.01, 5.0, 1.0)
        assertEquals(12.0, areas(floor(*nearly.toTypedArray())).single(), .05)
    }

    @Test fun namesAreNumberedReplacedAndRemoved() {
        var house = floor(*box(1.0, 1.0, 8.0, 11.0), wall(1.0, 6.0, 8.0, 6.0), wall(4.5, 6.0, 4.5, 11.0))
        fun names() = PlanRooms.find(house).all.map { it.name }
        fun rename(index: Int, name: String) { house = PlanRooms.rename(house, PlanRooms.find(house).all[index], name) }
        rename(0, "  Sala ")
        rename(1, "Quarto")
        rename(2, "quarto")
        assertEquals(listOf("Sala", "Quarto", "quarto 2"), names())
        rename(1, "Quarto")
        assertEquals("Repetir o próprio nome não numera", listOf("Sala", "Quarto", "quarto 2"), names())
        rename(2, "Suíte")
        rename(0, " ")
        assertEquals(listOf(null, "Quarto", "Suíte"), names())
        assertEquals(2, house.roomNames.size)
    }

    @Test fun aNameFollowsItsRoomWhenTheWallsMove() {
        val house = floor(*box(1.0, 1.0, 9.0, 4.0), wall(7.0, 1.0, 7.0, 4.0)).let {
            PlanRooms.rename(PlanRooms.rename(it, PlanRooms.find(it).all[0], "Sala"), PlanRooms.find(it).all[1], "Banheiro")
        }
        val moved = house.copy(walls = house.walls.dropLast(1) + wall(2.5, 1.0, 2.5, 4.0))
        assertEquals("O ponto do nome ficou no cômodo vizinho", "Sala", PlanRooms.find(moved).at(at(8.0, 2.5))!!.name)
        val kept = PlanRooms.find(PlanRooms.keepNames(house, moved))
        assertEquals("Sala", kept.at(at(1.5, 2.5))!!.name)
        assertEquals("Banheiro", kept.at(at(8.0, 2.5))!!.name)
    }

    @Test fun theLabelStaysInsideAnyShape() {
        val shapes = listOf(floor(*box(1.0, 1.0, 9.0, 2.0)),
            floor(wall(1.0, 1.0, 9.0, 1.0), wall(9.0, 1.0, 9.0, 9.0), wall(9.0, 9.0, 8.0, 9.0), wall(8.0, 9.0, 8.0, 2.0),
                wall(8.0, 2.0, 1.0, 2.0), wall(1.0, 2.0, 1.0, 1.0)),
            floor(wall(1.0, 1.0, 1.5, 1.0), wall(1.5, 1.0, 9.5, 15.0), wall(9.5, 15.0, 9.0, 15.0), wall(9.0, 15.0, 1.0, 1.0)))
        shapes.forEach { shape ->
            val room = PlanRooms.find(shape).all.single()
            assertTrue(room.contains(PlanRooms.center(shape, room)))
        }
        val rectangle = PlanRooms.find(shapes[0]).all.single()
        assertEquals("No meio quando o meio serve", at(5.0, 1.5), PlanRooms.center(shapes[0], rectangle))
        assertFalse(rectangle.contains(at(5.0, 2.5)))
    }
}
