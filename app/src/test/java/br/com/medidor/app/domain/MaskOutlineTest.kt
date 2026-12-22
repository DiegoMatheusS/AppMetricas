package br.com.medidor.app.domain

import java.util.Random
import kotlin.math.hypot
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaskOutlineTest {
    private val image = MaskRegion.whole(640, 480)
    private val touch = 300.0 to 220.0
    private val sheet = listOf(150.3 to 120.8, 430.6 to 96.2, 487.4 to 330.1, 121.9 to 352.7)

    /** Mask of 256 × 256 cells over an image of 640 × 480 pixels, blurred and noisy like a real one. */
    private fun mask(shape: List<Pair<Double, Double>>, noise: Double = .4, extra: (Double, Double) -> Double = { _, _ -> -9.0 }): ObjectMask {
        val random = Random(4)
        return ObjectMask(256, 256, FloatArray(256 * 256) { index ->
            val x = (index % 256 + .5) * 640 / 256
            val y = (index / 256 + .5) * 480 / 256
            val depth = shape.indices.minOf { i ->
                val (ax, ay) = shape[i]
                val (bx, by) = shape[(i + 1) % shape.size]
                ((bx - ax) * (y - ay) - (by - ay) * (x - ax)) / hypot(bx - ax, by - ay)
            }
            (maxOf(depth, extra(x, y)).coerceIn(-6.0, 6.0) + random.nextGaussian() * noise).toFloat()
        }, image)
    }

    private fun assertCorners(expected: List<Pair<Double, Double>>, outline: MaskOutline.Outline?, tolerance: Double) {
        assertNotNull(outline)
        assertEquals(expected.size, outline!!.corners.size)
        for (corner in expected) assertTrue("$corner em ${outline.corners}",
            outline.corners.minOf { hypot(it.first - corner.first, it.second - corner.second) } <= tolerance)
    }

    @Test fun cornersAreMorePreciseThanTheCellsOfTheMask() {
        assertCorners(sheet, MaskOutline.find(mask(sheet, noise = 0.0), 640, 480, touch), .3)
        assertCorners(sheet, MaskOutline.find(mask(sheet), 640, 480, touch), .7)
    }

    @Test fun onlyThePartUnderTheTouchIsOutlined() {
        val other = { x: Double, y: Double -> min(60 - hypot(x - 570, y - 90), 6.0) }
        assertCorners(sheet, MaskOutline.find(mask(sheet, extra = other), 640, 480, touch), .7)
        assertNull(MaskOutline.find(mask(sheet), 640, 480, 32.0 to 24.0))
    }

    @Test fun holesInsideTheObjectDoNotMatter() {
        val holed = mask(sheet)
        for (y in 90..100) for (x in 100..150) holed.values[y * 256 + x] = -5f
        assertCorners(sheet, MaskOutline.find(holed, 640, 480, touch), .7)
    }

    @Test fun objectCutOffByTheImageIsNotOutlined() {
        assertNull(MaskOutline.find(mask(listOf(150.0 to -40.0, 430.0 to -40.0, 487.0 to 330.0, 122.0 to 352.0)), 640, 480, touch))
        assertNull(MaskOutline.find(mask(listOf(150.0 to 1.5, 430.0 to 1.5, 487.0 to 330.0, 122.0 to 352.0), noise = 0.0), 640, 480, touch))
    }

    @Test fun roundObjectsKeepTheirSize() {
        val round = ObjectMask(256, 256, FloatArray(256 * 256) { index ->
            (90 - hypot((index % 256 + .5) * 2.5 - 320, (index / 256 + .5) * 1.875 - 240)).toFloat()
        }, image)
        val outline = MaskOutline.find(round, 640, 480, touch)!!
        assertTrue(outline.corners.size in 6..12)
        assertTrue(outline.trace.all { hypot(it.first - 320, it.second - 240) in 89.0..91.0 })
        assertTrue(outline.corners.all { hypot(it.first - 320, it.second - 240) in 88.0..96.0 })
    }

    @Test fun specksAreIgnored() {
        assertNull(MaskOutline.find(ObjectMask(32, 32, FloatArray(1024) { if (it in 500..505) 3f else -3f }, image), 640, 480, 412.0 to 235.0))
    }

    @Test fun aMaskMayCoverOnlyPartOfTheImage() {
        val region = MaskRegion(90.0, -40.0, 420.0, 420.0)
        val near = ObjectMask(128, 128, FloatArray(128 * 128) { index ->
            val x = region.left + (index % 128 + .5) * region.width / 128
            val y = region.top + (index / 128 + .5) * region.height / 128
            sheet.indices.minOf { i ->
                val (ax, ay) = sheet[i]
                val (bx, by) = sheet[(i + 1) % sheet.size]
                ((bx - ax) * (y - ay) - (by - ay) * (x - ax)) / hypot(bx - ax, by - ay)
            }.coerceIn(-6.0, 6.0).toFloat()
        }, region)
        assertCorners(sheet, MaskOutline.find(near, 640, 480, touch), .3)
    }
}
