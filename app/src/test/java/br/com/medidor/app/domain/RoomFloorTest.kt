package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomFloorTest {
    /** An L of 14 m². */
    private val corner = RoomShape(listOf(RoomPoint(-1.0, 2.0), RoomPoint(4.0, 2.0), RoomPoint(4.0, 4.0),
        RoomPoint(1.0, 4.0), RoomPoint(1.0, 6.0), RoomPoint(-1.0, 6.0)), 2.684)

    private fun lengths(floor: PlanFloor) = floor.walls.map { FloorPlanMath.wallLengthMeters(floor, it)!! }

    @Test fun lengthsAreaHeightAndNameStayAsMeasured() {
        val floor = RoomFloor.convert(corner, "Sala", PlanFloor("Térreo"))
        corner.wallLengths.zip(lengths(floor)).forEach { (measured, drawn) -> assertEquals(measured, drawn, .001) }
        val room = PlanRooms.find(floor).all.single()
        assertEquals(14.0, room.areaM2, .01)
        assertEquals("Sala", room.name)
        assertEquals(2.68, floor.wallHeightMeters, 1e-9)
        assertEquals(5.0, floor.knownMeters, 1e-9)
        assertEquals(PlanTool.ADJUST, PlanTool.starting(floor.copy(imageFile = "a.jpg")))
    }

    @Test fun doorsAndWindowsStayWhereTheyWereMarked() {
        val door = RoomOpening(0, OpeningType.DOOR, .5, .8, 0.0, 2.1)
        val window = RoomOpening(5, OpeningType.WINDOW, 1.0, 1.5, .9, 1.2)
        val floor = RoomFloor.convert(corner.copy(openings = listOf(door, window)), "Sala", PlanFloor("Térreo"))
        assertEquals(listOf(OpeningType.DOOR to 0, OpeningType.WINDOW to 5), floor.openings.map { it.type to it.wallIndex })
        listOf(door, window).zip(floor.openings).forEach { (marked, drawn) ->
            val range = FloorPlanMath.openingRange(floor, drawn)!!
            assertEquals(marked.start, range.start, .002)
            assertEquals(marked.end, range.endInclusive, .002)
            assertEquals(marked.sill, drawn.sillMeters, 1e-9)
            assertEquals(marked.height, drawn.heightMeters, 1e-9)
        }
        assertEquals("Sala", floor.roomNames.single().name)
    }

    @Test fun anOpeningOfTheWholeWallFitsAndOneAboveAnotherIsLeftOut() {
        val whole = RoomOpening(1, OpeningType.DOOR, 0.0, 2.0, 0.0, 2.684)
        val low = RoomOpening(0, OpeningType.WINDOW, 1.0, 1.0, .3, .5)
        val floor = RoomFloor.convert(corner.copy(openings = listOf(whole, low, low.copy(sill = 1.5))), "Sala", PlanFloor("Térreo"))
        assertEquals(listOf(1, 0), floor.openings.map { it.wallIndex })
        assertEquals(2.0, floor.openings.first().widthMeters, .003)
        assertEquals(.3, floor.openings.last().sillMeters, 0.0)
    }

    @Test fun cornersKeepTheirPlaceSeenFromAbove() {
        val floor = RoomFloor.convert(corner, "", PlanFloor("Térreo"))
        // One meter of space around: the first corner is the upper-left one of the sheet of 7 by 6 m.
        val start = floor.walls.first().start
        assertEquals(1.0 / 7, start.x.toDouble(), .001)
        assertEquals(1.0 / 6, start.y.toDouble(), .001)
        assertEquals(6.0 / 7, floor.walls.first().end.x.toDouble(), .001)
        assertTrue(PlanRooms.find(floor).looseEnds.isEmpty())
    }

    @Test fun imageIsLargeEnoughToEditAndSmallEnoughToOpen() {
        fun square(side: Double) = RoomFloor.convert(RoomShape(listOf(RoomPoint(0.0, 0.0), RoomPoint(side, 0.0),
            RoomPoint(side, side), RoomPoint(0.0, side)), 2.5), "Sala", PlanFloor("Térreo"))
        for (side in listOf(.8, 3.0, 12.0, 60.0)) {
            val floor = square(side)
            assertTrue("$side m", floor.imageWidth in 400..1601 && floor.imageHeight in 400..1601)
            assertEquals(side * side, PlanRooms.find(floor).all.single().areaM2, side * side * .001)
        }
    }

    @Test fun whatWasMarkedOverTheOldPlanIsRemovedButTheFloorStaysInPlace() {
        val old = PlanFloor("Andar 2", "a.jpg", 1000, 500, knownMeters = 3.0, offsetXMeters = 1.5, rotationDegrees = 90.0,
            walls = listOf(PlanWall(PlanPoint(0f, 0f), PlanPoint(1f, 1f))), alignmentPoint = PlanPoint(.5f, .5f),
            openings = listOf(PlanOpening(0, OpeningType.DOOR, .5, .8, 0.0, 2.1)), sheetWidthCm = 21.0,
            roomNames = listOf(RoomName(PlanPoint(.5f, .5f), "Antigo")))
        val floor = RoomFloor.convert(corner, "Novo", old)
        assertEquals("Andar 2", floor.title)
        assertEquals(1.5, floor.offsetXMeters, 0.0)
        assertEquals(90.0, floor.rotationDegrees, 0.0)
        assertTrue(floor.openings.isEmpty())
        assertNull(floor.alignmentPoint)
        assertNull(floor.sheetWidthCm)
        assertNull("A imagem antiga não serve mais", floor.imageFile)
        assertEquals(listOf("Novo"), floor.roomNames.map { it.name })
    }

    @Test fun squaresHaveOneMeterAndPassByTheRoom() {
        val floor = RoomFloor.convert(corner, "Sala", PlanFloor("Térreo"))
        val (vertical, horizontal) = RoomFloor.grid(floor)
        val meter = FloorPlanMath.pixelsPerMeter(floor)!!
        assertEquals(6, vertical.size)
        assertEquals(5, horizontal.size)
        assertEquals(meter, vertical[0].toDouble(), .01)
        assertEquals(floor.walls.first().start.x * floor.imageWidth.toDouble(), vertical[0].toDouble(), .5)
        assertTrue(RoomFloor.grid(PlanFloor("Sem escala")).first.isEmpty())
    }

    @Test fun theRoomCanGoStraightToPaperAndCad() {
        val floor = RoomFloor.convert(corner, "Sala", PlanFloor("Térreo"))
        val plan = ArchitectPlan(listOf(floor))
        assertTrue(PlanDxf.canExport(plan))
        assertEquals(2, ReportContent.architect("Sala", plan, "").size)
    }
}
