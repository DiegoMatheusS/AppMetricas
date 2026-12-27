package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Test

class ArchitectGeometryTest {
    private val calibratedFloor = PlanFloor(
        title = "Térreo",
        imageWidth = 1000,
        imageHeight = 500,
        knownMeters = 4.0,
        referenceStart = PlanPoint(0.1f, 0.1f),
        referenceEnd = PlanPoint(0.5f, 0.1f)
    )

    @Test fun knownSegmentSetsPixelsPerMeter() {
        assertEquals(100.0, FloorPlanMath.pixelsPerMeter(calibratedFloor)!!, 0.0001)
    }

    @Test fun wallLengthUsesImageDimensionsNotScreenAspectRatio() {
        val wall = PlanWall(PlanPoint(0.1f, 0.2f), PlanPoint(0.1f, 0.6f))
        assertEquals(2.0, FloorPlanMath.wallLengthMeters(calibratedFloor, wall)!!, 0.001)
    }

    @Test fun totalsWorkAcrossWalls() {
        val walls = listOf(
            PlanWall(PlanPoint(0.0f, 0.0f), PlanPoint(0.2f, 0.0f)),
            PlanWall(PlanPoint(0.2f, 0.0f), PlanPoint(0.2f, 0.4f))
        )
        assertEquals(4.0, FloorPlanMath.totalWallMeters(calibratedFloor.copy(walls = walls))!!, 0.0001)
    }

    @Test fun uncalibratedPlanNeverPretendsToBeScaled() {
        val unscaled = calibratedFloor.copy(referenceEnd = null)
        assertFalse(unscaled.calibrated)
        assertNull(FloorPlanMath.totalWallMeters(unscaled))
        assertNull(FloorPlanMath.worldPointMeters(unscaled, PlanPoint(.5f, .5f)))
    }

    @Test fun zeroLengthReferenceRejected() {
        val bad = calibratedFloor.copy(referenceEnd = calibratedFloor.referenceStart)
        assertNull(FloorPlanMath.pixelsPerMeter(bad))
    }

    @Test fun aFloorThatGoesAwayCanComeBackWhereItWas() {
        val plan = ArchitectPlan(listOf(PlanFloor("Térreo", knownMeters = 1.0), PlanFloor("2º andar", knownMeters = 2.0),
            PlanFloor("Cobertura", knownMeters = 3.0), PlanFloor("4º andar", knownMeters = 4.0)), selectedFloor = 1)
        val less = plan.without(1)
        assertEquals("Os de cima descem", listOf("Térreo", "Cobertura", "3º andar"), less.floors.map { it.title })
        assertEquals(listOf(1.0, 3.0, 4.0), less.floors.map { it.knownMeters })
        assertEquals("Fica aberto o de baixo", 0, less.selectedFloor)
        assertEquals(plan, less.with(1, plan.floors[1]))
        assertEquals("O de cima vira o térreo", listOf("Térreo", "Cobertura", "3º andar"), plan.without(0).floors.map { it.title })
        assertEquals(2.0, plan.without(0).floors[0].knownMeters, .0)
        val single = ArchitectPlan()
        assertEquals("O último não sai", single, single.without(0))
    }
}
