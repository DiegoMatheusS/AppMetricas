package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class PhotoScaleTest {
    private val width = 3000
    private val height = 4000

    /** Pinhole photograph of the table (millimeters) by a phone inclined by [tilt] degrees. */
    private fun photo(x: Double, y: Double, tilt: Double, focal: Double = 2900.0): NormalizedPoint {
        val a = Math.toRadians(tilt)
        val depth = 900 - y * sin(a)
        return NormalizedPoint(((focal * x / depth + width / 2) / width).toFloat(),
            ((focal * y * cos(a) / depth + height / 2) / height).toFloat())
    }

    private fun a4(tilt: Double, landscape: Boolean = false): List<NormalizedPoint> {
        val w = if (landscape) 297.0 else 210.0
        val h = if (landscape) 210.0 else 297.0
        return listOf(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2).map { photo(it.first, it.second, tilt) }
    }

    @Test fun sheetCorrectsAnInclinedPhotographWhereASingleLineFails() {
        for (tilt in listOf(0.0, 20.0, 40.0)) {
            val corners = a4(tilt)
            val sheet = PhotoScale.sheet(corners, ReferenceSheet.A4, width, height)!!
            val from = photo(-150.0, 180.0, tilt); val to = photo(150.0, 180.0, tilt)
            assertEquals(300.0, sheet.distance(from, to)!!, .5)
            val up = photo(130.0, -120.0, tilt); val down = photo(130.0, 180.0, tilt)
            assertEquals(300.0, sheet.distance(up, down)!!, .5)
        }
        val line = a4(40.0).let { PhotoScale.line(it[0], it[1], 210.0, width, height)!! }
        assertTrue(line.distance(photo(-150.0, 180.0, 40.0), photo(150.0, 180.0, 40.0))!! > 340)
    }

    @Test fun recognizesTheLongSideEvenWhenPerspectiveShortensIt() {
        for (landscape in listOf(false, true)) for (tilt in listOf(0.0, 30.0, 50.0)) {
            val corners = a4(tilt, landscape)
            val scale = PhotoScale.sheet(corners, ReferenceSheet.A4, width, height)!!
            assertEquals("inclinação=$tilt paisagem=$landscape", if (landscape) 297.0 else 210.0,
                scale.distance(corners[0], corners[1])!!, .5)
        }
    }

    @Test fun turningTheSheetExchangesItsSides() {
        val corners = a4(30.0)
        val scale = PhotoScale.sheet(corners, ReferenceSheet.A4, width, height, turned = true)!!
        assertEquals(297.0, scale.distance(corners[0], corners[1])!!, .5)
        assertEquals(210.0, scale.distance(corners[1], corners[2])!!, .5)
    }

    @Test fun cornersMayBeMarkedInAnyOrder() {
        val corners = a4(25.0)
        val scale = PhotoScale.sheet(listOf(corners[2], corners[0], corners[3], corners[1]), ReferenceSheet.A4, width, height)!!
        assertEquals(210.0, scale.distance(corners[0], corners[1])!!, .5)
        assertEquals(210.0 * 297.0, scale.area(corners)!!, 100.0)
    }

    @Test fun marginGrowsAwayFromTheSheet() {
        val corners = a4(30.0)
        fun margin(x: Double, y: Double): Double = PhotoScale.sheetMargin(corners, ReferenceSheet.A4, width, height, false,
            listOf(photo(x, y, 30.0), photo(x + 100, y, 30.0))) { scale, (a, b) -> scale.distance(a, b) }!!
        assertTrue(margin(-50.0, 0.0) in .1..2.0)
        assertTrue(margin(250.0, 0.0) > margin(-50.0, 0.0) * 1.5)
        val border = listOf(NormalizedPoint(0f, 0f), NormalizedPoint(1f, 1f))
        assertNotNull(PhotoScale.sheetMargin(a4(0.0), ReferenceSheet.A4, width, height, false, border) { scale, (a, b) -> scale.distance(a, b) })
        assertNull(PhotoScale.sheetMargin(corners.take(3), ReferenceSheet.A4, width, height, false, corners) { scale, m -> scale.area(m) })
    }

    @Test fun invalidReferencesAreRejected() {
        val p = NormalizedPoint(.5f, .5f)
        assertNull(PhotoScale.sheet(listOf(p, p, p, p), ReferenceSheet.CARD, width, height))
        assertNull(PhotoScale.sheet(a4(0.0).take(3), ReferenceSheet.A4, width, height))
        assertNull(PhotoScale.line(p, p, 100.0, width, height))
    }

    @Test fun aPathAddsUpItsStretches() {
        val scale = PhotoScale.sheet(a4(30.0), ReferenceSheet.A4, width, height)!!
        val points = listOf(-150.0 to 180.0, 150.0 to 180.0, 150.0 to -120.0).map { photo(it.first, it.second, 30.0) }
        assertEquals(600.0, scale.path(points)!!, 1.0)
        assertEquals(scale.distance(points[0], points[1])!!, scale.path(points.take(2))!!, 1e-9)
        assertNull(scale.path(points.take(1)))
    }
}
