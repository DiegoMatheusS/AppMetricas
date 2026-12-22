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

    @Test fun cornersMayBeMarkedInAnyOrder() {
        val corners = a4(25.0)
        val scale = PhotoScale.sheet(listOf(corners[2], corners[0], corners[3], corners[1]), ReferenceSheet.A4, width, height)!!
        assertEquals(210.0, scale.distance(corners[0], corners[1])!!, .5)
        assertEquals(210.0 * 297.0, scale.area(corners)!!, 100.0)
    }

    @Test fun invalidReferencesAreRejected() {
        val p = NormalizedPoint(.5f, .5f)
        assertNull(PhotoScale.sheet(listOf(p, p, p, p), ReferenceSheet.CARD, width, height))
        assertNull(PhotoScale.sheet(a4(0.0).take(3), ReferenceSheet.A4, width, height))
        assertNull(PhotoScale.line(p, p, 100.0, width, height))
    }

    @Test fun marginGrowsWithASmallerReference() {
        val a = NormalizedPoint(.1f, .5f); val b = NormalizedPoint(.9f, .5f)
        val large = PhotoScale.line(NormalizedPoint(.1f, .1f), NormalizedPoint(.9f, .1f), 200.0, width, height)!!
        val small = PhotoScale.line(NormalizedPoint(.1f, .1f), NormalizedPoint(.2f, .1f), 25.0, width, height)!!
        assertEquals(200.0, large.distance(a, b)!!, .001)
        assertEquals(200.0, small.distance(a, b)!!, .001)
        assertTrue(small.distanceMargin(a, b)!! > large.distanceMargin(a, b)!! * 3)
    }
}
