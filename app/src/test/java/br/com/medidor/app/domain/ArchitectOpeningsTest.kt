package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchitectOpeningsTest {
    private val room = PlanFloor(
        title = "Térreo",
        imageWidth = 1000,
        imageHeight = 500,
        knownMeters = 4.0,
        referenceStart = PlanPoint(.1f, .1f),
        referenceEnd = PlanPoint(.5f, .1f),
        wallHeightMeters = 2.7,
        walls = listOf(PlanWall(PlanPoint(.1f, .25f), PlanPoint(.5f, .25f)))
    )

    @Test fun doorCutsWallToGround() {
        val door = PlanOpening(0, OpeningType.DOOR, .5, .9, 0.0, 2.1)
        assertTrue(FloorPlanMath.canAddOpening(room, door))
        assertEquals(4.0 * 2.7 - .9 * 2.1, frontArea(room.copy(openings = listOf(door))), .001)
    }

    @Test fun windowLeavesUpperAndLowerWalls() {
        val window = PlanOpening(0, OpeningType.WINDOW, .5, 1.2, .9, 1.2)
        assertTrue(FloorPlanMath.canAddOpening(room, window))
        assertEquals(4.0 * 2.7 - 1.2 * 1.2, frontArea(room.copy(openings = listOf(window))), .001)
    }

    /** One face of the only wall, which goes from left to right. */
    private fun frontArea(floor: PlanFloor) = PlanModel.of(ArchitectPlan(listOf(floor)), true).surfaces()
        .filter { it.material == ModelMaterial.WALL && it.normal.y < -.9 }.sumOf { face ->
            (face.corners.maxOf { it.x } - face.corners.minOf { it.x }) * (face.corners.maxOf { it.z } - face.corners.minOf { it.z })
        }

    @Test fun overlappingAndOutOfBoundsAperturesRejected() {
        val door = PlanOpening(0, OpeningType.DOOR, .5, 1.0, 0.0, 2.1)
        val first = room.copy(openings = listOf(door))
        val overlapping = PlanOpening(0, OpeningType.WINDOW, .6, 1.0, 1.0, 1.0)
        assertFalse(FloorPlanMath.canAddOpening(first, overlapping))
        assertFalse(FloorPlanMath.canAddOpening(first, door.copy(centerFraction = .05)))
        assertFalse(FloorPlanMath.canAddOpening(first, door.copy(heightMeters = 3.0)))
        assertFalse(FloorPlanMath.canAddOpening(first, door.copy(wallIndex = 2)))
    }

    @Test fun doorRequiresGroundContactAndValidScale() {
        val floating = PlanOpening(0, OpeningType.DOOR, .5, .9, .3, 2.0)
        assertFalse(FloorPlanMath.canAddOpening(room, floating))
        assertFalse(FloorPlanMath.canAddOpening(
            room.copy(referenceEnd = null), floating.copy(sillMeters = 0.0)))
    }
}
