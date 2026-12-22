package br.com.medidor.app.domain

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeSearchTest {
    private val sheet = listOf(200.0 to 140.0, 420.0 to 120.0, 450.0 to 330.0, 190.0 to 340.0)
    private val box = listOf(500.0 to 60.0, 580.0 to 60.0, 580.0 to 140.0, 500.0 to 140.0)
    private val regions = mutableListOf<MaskRegion>()

    /** Answers with the shape that [chosen] picks for the touch, as an ideal model would. */
    private fun search(chosen: (MaskRegion, Pair<Double, Double>) -> List<Pair<Double, Double>>?) = EdgeSearch { region, touch ->
        regions += region
        val shape = chosen(region, touch)
        ObjectMask(128, 128, FloatArray(128 * 128) { index ->
            val x = region.left + (index % 128 + .5) * region.width / 128
            val y = region.top + (index / 128 + .5) * region.height / 128
            if (shape == null) -1f else shape.indices.minOf { i ->
                val (ax, ay) = shape[i]
                val (bx, by) = shape[(i + 1) % shape.size]
                ((bx - ax) * (y - ay) - (by - ay) * (x - ax)) / hypot(bx - ax, by - ay)
            }.coerceIn(-6.0, 6.0).toFloat()
        }, region)
    }

    private fun under(touch: Pair<Double, Double>) = listOf(sheet, box).firstOrNull { AutomaticContourGeometry.contains(it, touch) }

    private fun assertCorners(expected: List<Pair<Double, Double>>, outline: MaskOutline.Outline?) {
        assertNotNull(outline)
        assertEquals(expected.size, outline!!.corners.size)
        for (corner in expected) assertTrue(outline.corners.minOf { hypot(it.first - corner.first, it.second - corner.second) } < 1.0)
    }

    @Test fun aNewObjectIsConfirmedByACloserLook() {
        assertCorners(sheet, search { _, touch -> under(touch) }.find(640, 480, 300.0 to 200.0))
        assertEquals(2, regions.size)
        assertEquals(640.0, regions[0].width, 0.0)
        assertTrue(regions[1].width < 520)
        assertEquals(regions[1].width, regions[1].height, 1e-9)
    }

    @Test fun anAnswerThatChangesWithTheLookIsNotAnObject() {
        val smaller = listOf(260.0 to 180.0, 360.0 to 180.0, 360.0 to 270.0, 260.0 to 270.0)
        assertNull(search { region, _ -> if (region.width == 640.0) sheet else smaller }.find(640, 480, 300.0 to 200.0))
        assertNull(search { region, _ -> sheet.takeIf { region.width == 640.0 } }.find(640, 480, 300.0 to 200.0))
    }

    @Test fun theFollowedObjectNeedsOneLook() {
        val before = sheet.map { it.first - 12 to it.second + 9 }
        assertCorners(sheet, search { _, touch -> under(touch) }.find(640, 480, 300.0 to 200.0, before))
        assertEquals(1, regions.size)
    }

    @Test fun anotherObjectUnderTheTargetIsPreferred() {
        assertCorners(box, search { _, touch -> under(touch) }.find(640, 480, 540.0 to 100.0, sheet))
    }

    @Test fun theFollowedObjectIsKeptWhenTheTargetIsEmpty() {
        assertCorners(sheet, search { _, touch -> under(touch) }.find(640, 480, 60.0 to 420.0, sheet))
        assertNull(search { _, touch -> under(touch) }.find(640, 480, 60.0 to 420.0))
    }

    @Test fun aFollowedObjectThatBecomesVeryDifferentIsRecognizedAgain() {
        val half = listOf(200.0 to 140.0, 310.0 to 130.0, 320.0 to 335.0, 190.0 to 340.0)
        assertCorners(sheet, search { _, touch -> under(touch) }.find(640, 480, 300.0 to 200.0, half))
        assertTrue(regions.size >= 2)
    }

    @Test fun aTargetOutsideTheImageFindsNothing() {
        assertNull(search { _, _ -> sheet }.find(640, 480, -5.0 to 200.0))
        assertTrue(regions.isEmpty())
    }
}
