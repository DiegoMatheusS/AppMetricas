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

    @Test fun aNewObjectIsConfirmedByAnotherTouchAndSeenCloser() {
        val touches = mutableListOf<Pair<Double, Double>>()
        assertCorners(sheet, search { _, touch -> touches += touch; under(touch) }.find(640, 480, 230.0 to 170.0))
        assertEquals(listOf(640.0, 640.0), regions.take(2).map { it.width })
        assertTrue(hypot(touches[1].first - 230, touches[1].second - 170) > 30)
        assertEquals(3, regions.size)
        assertTrue(regions[2].width < 520)
        assertEquals(regions[2].width, regions[2].height, 1e-9)
    }

    @Test fun aTouchInTheMiddleIsAlsoComparedWithAnotherPlace() {
        val touches = mutableListOf<Pair<Double, Double>>()
        val middle = AutomaticContourGeometry.centroid(sheet)!!
        assertCorners(sheet, search { _, touch -> touches += touch; under(touch) }.find(640, 480, middle))
        assertTrue(hypot(touches[1].first - middle.first, touches[1].second - middle.second) > 20)
    }

    @Test fun anAnswerThatChangesWithTheTouchIsNotAnObject() {
        val touch = 230.0 to 170.0
        val smaller = listOf(260.0 to 180.0, 360.0 to 180.0, 360.0 to 270.0, 260.0 to 270.0)
        assertNull(search { _, at -> if (at == touch) sheet else smaller }.find(640, 480, touch))
        assertNull(search { _, at -> sheet.takeIf { at == touch } }.find(640, 480, touch))
    }

    @Test fun aPartSeenOnlyFromCloseDoesNotReplaceTheObject() {
        val part = listOf(210.0 to 150.0, 300.0 to 150.0, 300.0 to 240.0, 210.0 to 240.0)
        assertCorners(sheet, search { region, _ -> if (region.width == 640.0) sheet else part }.find(640, 480, 230.0 to 170.0))
    }

    @Test fun theTouchedPartOfTheFollowedObjectIsUsed() {
        val touches = mutableListOf<Pair<Double, Double>>()
        search { _, touch -> touches += touch; sheet }.find(640, 480, 230.0 to 170.0, sheet)
        assertEquals(listOf(230.0 to 170.0), touches)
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
