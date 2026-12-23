package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningMagnetTest {
    /** 100 pixels per meter: a wall of 6 m from left to right and one of 4 m going down from its end. */
    private val floor = PlanFloor("Térreo", "a.jpg", 1000, 1000, 10.0, PlanPoint(0f, 0f), PlanPoint(1f, 0f),
        walls = listOf(PlanWall(at(200, 300), at(800, 300)), PlanWall(at(800, 300), at(800, 700))))
    private val left = OpeningModel.LEFT_DOOR.piece
    private val window = OpeningModel.WINDOW.piece

    private fun at(x: Int, y: Int) = PlanPoint(x / 1000f, y / 1000f)
    private fun drop(piece: OpeningPiece, x: Int, y: Int, on: PlanFloor = floor) = OpeningMagnet.snap(on, piece, at(x, y), reach = 40.0)
    private fun PlanFloor.with(vararg openings: PlanOpening) = copy(openings = openings.toList())
    private fun start(opening: PlanOpening, on: PlanFloor = floor) = FloorPlanMath.openingRange(on, opening)!!.start

    @Test fun onlyAWallNearbyPulls() {
        val door = drop(left, 500, 330)!!
        assertEquals(0, door.wallIndex)
        assertEquals("No lugar do dedo", .5, door.centerFraction, 1e-3)
        assertTrue(FloorPlanMath.canAddOpening(floor, door))
        assertNull("Longe das paredes", drop(left, 500, 500))
        assertNull("Depois da ponta da parede", drop(left, 100, 300))
        assertEquals("Entre duas, a mais próxima", 1, drop(left, 780, 330)!!.wallIndex)
    }

    @Test fun itNeverPassesTheEndsOfTheWall() {
        assertEquals("Encosta no canto", 0.0, start(drop(left, 190, 310)!!), .02)
        assertEquals(6.0 - 1.2, start(drop(window, 799, 280)!!), .02)
    }

    @Test fun itGoesBesideAnotherOpening() {
        val there = floor.with(PlanOpening(0, OpeningType.WINDOW, .5, 1.2, .9, 1.2))
        val door = drop(left, 520, 300, there)!!
        assertTrue(FloorPlanMath.canAddOpening(there, door))
        assertEquals("Do lado em que o dedo está", 3.6, start(door, there), .02)
    }

    @Test fun aShortWallGetsASmallerOneOrNone() {
        fun wall(length: Int) = floor.copy(walls = listOf(PlanWall(at(200, 300), at(200 + length, 300))))
        assertEquals(.7, drop(left, 230, 300, wall(70))!!.widthMeters, .02)
        assertNull(drop(left, 210, 300, wall(30)))
        assertNull("Sem escala não há medida", drop(left, 500, 300, floor.copy(referenceEnd = null)))
    }

    @Test fun aWindowThatIsTooHighForTheWallGetsLower() {
        val low = floor.copy(wallHeightMeters = 2.0)
        assertEquals(1.1, drop(window, 500, 300, low)!!.heightMeters, 1e-6)
        assertNull(drop(window, 500, 300, low)!!.swing)
    }

    /** Whoever goes out through a left-handed door has the hinge at the left, on any wall and to any side. */
    @Test fun theDoorOpensToTheSideOfTheFingerAndKeepsItsHand() {
        // The wall goes to the right: its right side is below it.
        assertEquals(DoorSwing(hingeAtStart = true, toTheRight = false), drop(left, 500, 270)!!.swing)
        assertEquals(DoorSwing(hingeAtStart = false, toTheRight = true), drop(left, 500, 330)!!.swing)
        // This one goes down: its right side is at the left of the picture.
        assertEquals(DoorSwing(hingeAtStart = true, toTheRight = false), drop(left, 830, 500)!!.swing)
        val right = OpeningModel.RIGHT_DOOR.piece
        assertEquals(DoorSwing(hingeAtStart = false, toTheRight = false), drop(right, 500, 270)!!.swing)
        assertEquals(DoorSwing(hingeAtStart = true, toTheRight = true), drop(right, 770, 500)!!.swing)
    }

    @Test fun aDoorTakenFromTheWallStaysAsItWasUntilItChangesSides() {
        for (swing in listOf(true, false).flatMap { a -> listOf(true, false).map { DoorSwing(a, it) } }) {
            val piece = OpeningPiece.of(PlanOpening(0, OpeningType.DOOR, .3, .9, 0.0, 2.1, swing))
            listOf(298, 300, 302).forEach { y ->
                val moved = drop(piece, 600, y)!!
                assertEquals("O dedo treme sobre a parede", swing, moved.swing)
                assertEquals(.9, moved.widthMeters, 0.0)
            }
            val across = drop(piece, 600, if (swing.toTheRight) 270 else 330)!!.swing!!
            assertEquals("Passou para o outro lado", DoorSwing(!swing.hingeAtStart, !swing.toTheRight), across)
        }
    }

    @Test fun theTouchFindsTheOpeningAndNotTheRestOfTheWall() {
        val plan = floor.with(PlanOpening(0, OpeningType.DOOR, .25, .8, 0.0, 2.1), PlanOpening(0, OpeningType.WINDOW, .5, 1.2, .9, 1.2))
        assertEquals(0, OpeningMagnet.at(plan, at(350, 310), 20.0))
        assertEquals("Perto das duas, a mais próxima", 1, OpeningMagnet.at(plan, at(430, 300), 40.0))
        assertNull(OpeningMagnet.at(plan, at(700, 300), 20.0))
        assertNull(OpeningMagnet.at(plan, at(350, 400), 20.0))
    }

    @Test fun aWindowBecomesADoorOnTheFloorAndBack() {
        val wide = PlanOpening(0, OpeningType.WINDOW, .5, 1.6, .9, 1.2)
        val door = wide.typeSwapped()
        assertEquals("Larga demais para uma folha só", DoorLeaf.DOUBLE, door.swing!!.leaf)
        assertEquals(0.0, door.sillMeters, 0.0)
        assertTrue(FloorPlanMath.canAddOpening(floor, door))
        assertEquals(wide, door.typeSwapped())
        assertEquals(DoorLeaf.SINGLE, wide.copy(widthMeters = .8).typeSwapped().swing!!.leaf)
    }

    @Test fun aDoorWithoutAKnownSideGetsOneWhenTurned() {
        val door = PlanOpening(0, OpeningType.DOOR, .5, .8, 0.0, 2.1)
        assertNotNull(door.hingeSwapped().swing)
        assertEquals(door.hingeSwapped(), door.hingeSwapped().hingeSwapped().hingeSwapped())
        assertEquals(!door.hingeSwapped().swing!!.toTheRight, door.hingeSwapped().sideSwapped().swing!!.toTheRight)
    }
}
