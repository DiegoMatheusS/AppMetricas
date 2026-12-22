package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class CenterDetailTest {
    private fun found(minX: Int, minY: Int, maxX: Int, maxY: Int) =
        PlanarContourResult(192, 144, minX, minY, maxX, maxY, (maxX - minX) * (maxY - minY), emptyList())

    @Test fun searchesAgainOnlyForMissingOrSmallCenteredObjects() {
        assertTrue(CenterDetail.worthwhile(null))
        assertTrue(CenterDetail.worthwhile(found(85, 60, 105, 80)))
        assertFalse("grande", CenterDetail.worthwhile(found(56, 42, 130, 100)))
        assertFalse("fora do centro", CenterDetail.worthwhile(found(20, 60, 40, 80)))
    }

    @Test fun positionsOfTheCenterReturnToTheFullImage() {
        val region = CenterDetail.region(640, 480)
        assertEquals(ImageRegion(160, 120, 320, 240), region)
        val (x, y) = region.toImage(ContourPixel(96, 72), 192, 144)
        assertEquals(160 + 96.5 * 320 / 192, x, 1e-9)
        assertEquals(120 + 72.5 * 240 / 144, y, 1e-9)
    }
}
