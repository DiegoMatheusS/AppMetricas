package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanSheetGeometryTest {
    private val sheet = listOf(PlanPoint(.1f, .2f), PlanPoint(.85f, .15f),
        PlanPoint(.9f, .85f), PlanPoint(.15f, .9f))

    @Test fun cornersInAnyOrderBecomeClockwiseFromUpperLeft() {
        assertEquals(sheet, PlanSheetGeometry.order(sheet.reversed(), 1200, 1600))
        assertEquals(sheet, PlanSheetGeometry.order(listOf(sheet[2], sheet[0], sheet[3], sheet[1]), 1600, 1200))
    }

    @Test fun defaultCornersCanBeRectified() {
        val corners = PlanSheetGeometry.defaultCorners
        assertEquals(corners, PlanSheetGeometry.order(corners, 1200, 1600))
        assertTrue(PlanRectification.targetSize(corners, 1200, 1600, 21.0, 29.7) != null)
    }

    @Test fun movingACornerKeepsTheOthersAndStaysInsideThePhoto() {
        val moved = PlanSheetGeometry.moveCorner(sheet, 1, .5f, -.05f)
        assertEquals(1f, moved[1].x, 0f)
        assertEquals(.1f, moved[1].y, 1e-6f)
        assertEquals(sheet.filterIndexed { index, _ -> index != 1 }, moved.filterIndexed { index, _ -> index != 1 })
    }

    @Test fun orientationFollowsTheVisibleProportions() {
        assertEquals(SheetSize(21.0, 29.7), PlanSheetGeometry.orientedSize(SheetFormat.A4, sheet, 1000, 1600))
        assertEquals(SheetSize(42.0, 29.7), PlanSheetGeometry.orientedSize(SheetFormat.A3, sheet, 1600, 1000))
    }

    @Test fun printedScaleCalibratesTheWholeSheetWidth() {
        val floor = PlanSheetGeometry.replaceImage(PlanFloor("Térreo"), "a.jpg", 1000, 1414,
            SheetSize(21.0, 29.7), 100)
        assertEquals(21.0, floor.sheetWidthCm!!, 1e-9)
        // 1:100 on a 21 cm sheet: half of the width is 10.5 m.
        assertEquals(10.5, FloorPlanMath.wallLengthMeters(floor,
            PlanWall(PlanPoint(.25f, .5f), PlanPoint(.75f, .5f)))!!, 1e-6)
        assertEquals(.01, ArPlacementMath.imageModelScale(.21, floor)!!, 1e-9)
    }

    @Test fun newImageClearsMarksFromThePreviousOne() {
        val before = PlanFloor("Térreo", "a.jpg", 100, 100, sheetWidthCm = 21.0,
            referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f),
            walls = listOf(PlanWall(PlanPoint(0f, 0f), PlanPoint(1f, 1f))))
        val after = PlanSheetGeometry.replaceImage(before, "b.jpg", 200, 300, printedScale = 100)
        assertEquals("b.jpg", after.imageFile)
        assertTrue(after.walls.isEmpty())
        assertNull(after.sheetWidthCm)
        assertFalse(after.calibrated)
    }
}
