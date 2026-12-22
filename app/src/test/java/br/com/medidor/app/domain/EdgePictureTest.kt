package br.com.medidor.app.domain

import kotlin.math.hypot
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgePictureTest {
    private val none = 128.toByte()

    private fun gray(width: Int, height: Int, padding: Int = 0, value: (Int, Int) -> Int): YuvPicture {
        val stride = width + padding
        val luma = ByteArray(stride * height) { if (it % stride < width) value(it % stride, it / stride).toByte() else 77 }
        val color = YuvPicture.Plane(ByteArray((width / 2) * (height / 2)) { none }, width / 2, 1)
        return YuvPicture(width, height, YuvPicture.Plane(luma, stride, 1), color, color)
    }

    @Test fun rowsMayHavePadding() {
        val picture = gray(8, 6, padding = 5) { x, y -> x * 20 + y }
        assertEquals(7 * 20 + 5, picture.luma(7, 5))
        val color = FloatArray(3)
        picture.read(7.5, 5.5, 1.0, color)
        assertArrayEquals(FloatArray(3) { 145f / 255 }, color, 1e-4f)
    }

    @Test fun brightnessIsReadBetweenThePixels() {
        val picture = gray(8, 6) { x, _ -> x * 20 }
        val color = FloatArray(3)
        picture.read(3.0, 2.0, 1.0, color)
        assertEquals(50f / 255, color[0], 1e-4f)
        picture.read(-40.0, 2.0, 1.0, color)
        assertEquals(0f, color[0], 1e-4f)
        picture.read(90.0, 2.0, 1.0, color)
        assertEquals(140f / 255, color[0], 1e-4f)
    }

    @Test fun coloursComeFromInterleavedPlanes() {
        // Red in the full range YUV of the camera: Y 76, U 85, V 255, with U and V sharing one buffer.
        val shared = ByteArray(8) { if (it % 2 == 0) 85 else 255.toByte() }
        val picture = YuvPicture(4, 4, YuvPicture.Plane(ByteArray(16) { 76 }, 4, 1),
            YuvPicture.Plane(shared.copyOfRange(0, 7), 4, 2), YuvPicture.Plane(shared.copyOfRange(1, 8), 4, 2))
        val color = FloatArray(3)
        picture.read(3.5, 3.5, 1.0, color)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), color, .01f)
    }

    @Test fun theTouchIsMarkedInTheRegion() {
        val input = FloatArray(64 * 64 * EdgeModelInput.CHANNELS)
        EdgeModelInput.fill(gray(40, 40) { _, _ -> 255 }, MaskRegion(10.0, 10.0, 20.0, 20.0), 20.0 to 15.0, 64, input)
        val marked = (0 until 64 * 64).filter { input[it * EdgeModelInput.CHANNELS + 3] == 1f }
        assertTrue(marked.size in 70..90)
        assertEquals(31.5, marked.map { it % 64 }.average(), .01)
        assertEquals(15.5, marked.map { it / 64 }.average(), .01)
        assertEquals(1f, input[0], 1e-4f)
    }

    @Test fun cornersComeFromTheEdgesOfThePictureNotOfTheMask() {
        val sheet = listOf(200.0 to 140.0, 420.0 to 120.0, 450.0 to 330.0, 190.0 to 340.0)
        fun depth(x: Double, y: Double) = sheet.indices.minOf { i ->
            val (ax, ay) = sheet[i]
            val (bx, by) = sheet[(i + 1) % sheet.size]
            ((bx - ax) * (y - ay) - (by - ay) * (x - ax)) / hypot(bx - ax, by - ay)
        }
        val picture = gray(640, 480) { x, y -> (60 + 160 * (depth(x + .5, y + .5) + .5).coerceIn(0.0, 1.0)).toInt() }
        // The mask is 4 pixels too big all around.
        val corners = EdgeCorners { region, _ ->
            ObjectMask(256, 256, FloatArray(256 * 256) { index ->
                (depth(region.left + (index % 256 + .5) * region.width / 256, region.top + (index / 256 + .5) * region.height / 256) + 4)
                    .coerceIn(-6.0, 6.0).toFloat()
            }, region)
        }.find(picture, 300.0 to 200.0)!!.corners
        assertEquals(4, corners.size)
        for (corner in sheet) assertTrue("$corner em $corners", corners.minOf { hypot(it.first - corner.first, it.second - corner.second) } < .5)
    }

    @Test fun photographsAreReadBetweenTheirPixels() {
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val picture = PixelPicture(8, 8, IntArray(64) { if (it % 8 < 4) red else blue })
        val color = FloatArray(3)
        picture.read(4.0, 4.0, 1.0, color)
        assertArrayEquals(floatArrayOf(.5f, 0f, .5f), color, .001f)
        picture.read(1.5, 30.0, 1.0, color)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), color, .001f)
        assertEquals(76, picture.luma(0, 0))
        assertEquals(29, picture.luma(7, 7))
    }

    @Test fun detailsSmallerThanTheStepAreAveraged() {
        val picture = PixelPicture(16, 16, IntArray(256) { if ((it % 16 + it / 16) % 2 == 0) -1 else 0xFF000000.toInt() })
        val color = FloatArray(3)
        for (step in listOf(2.0, 3.5, 4.0)) {
            picture.read(7.5, 8.5, step, color)
            assertArrayEquals(FloatArray(3) { .5f }, color, .01f)
        }
        // The halves keep the position of what is in the photograph.
        val edge = PixelPicture(64, 64, IntArray(4096) { if (it % 64 < 32) -1 else 0xFF000000.toInt() })
        edge.read(32.0, 20.0, 4.0, color)
        assertEquals(.5f, color[0], .01f)
        edge.read(28.0, 20.0, 4.0, color)
        assertEquals(1f, color[0], .01f)
    }
}
