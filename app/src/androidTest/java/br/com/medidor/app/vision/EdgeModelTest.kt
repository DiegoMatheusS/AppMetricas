package br.com.medidor.app.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.domain.EdgeCorners
import br.com.medidor.app.domain.PieceFinder
import br.com.medidor.app.domain.PieceInspector
import br.com.medidor.app.domain.PieceLook
import br.com.medidor.app.domain.PixelPicture
import br.com.medidor.app.domain.YuvPicture
import java.util.Random
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The segmentation model and its runtime have to work inside the installed app. */
@RunWith(AndroidJUnit4::class)
class EdgeModelTest {
    private val width = 640
    private val height = 480
    private val sheet = listOf(210.0 to 110.0, 430.0 to 96.0, 452.0 to 380.0, 188.0 to 372.0)

    /** Positive inside the sheet: how far the pixel is from the nearest edge. */
    private fun depth(x: Double, y: Double) = sheet.indices.minOf { i ->
        val (ax, ay) = sheet[i]
        val (bx, by) = sheet[(i + 1) % sheet.size]
        ((bx - ax) * (y - ay) - (by - ay) * (x - ax)) / hypot(bx - ax, by - ay)
    }

    private fun picture(withSheet: Boolean): YuvPicture {
        val random = Random(7)
        val luma = ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val table = 96 + 10 * ((x / 5 + y / 90) % 3)
            val paper = if (withSheet) (depth(x + .5, y + .5) + .5).coerceIn(0.0, 1.0) else 0.0
            (table * (1 - paper) + 222 * paper + random.nextGaussian() * 3).toInt().coerceIn(0, 255).toByte()
        }
        val neutral = YuvPicture.Plane(ByteArray(width * height / 4) { 128.toByte() }, width / 2, 1)
        return YuvPicture(width, height, YuvPicture.Plane(luma, width, 1), neutral, neutral)
    }

    @Test fun cornersOfASheetAreFoundOnTheDevice() {
        EdgeModel(InstrumentationRegistry.getInstrumentation().targetContext).use { model ->
            model.warmUp()
            val scene = picture(withSheet = true)
            val edges = EdgeCorners { region, touch -> model.mask(scene, region, touch) }
            val corners = edges.find(scene, 320.0 to 240.0)?.corners
            assertNotNull(corners)
            assertEquals(4, corners!!.size)
            for (corner in sheet) assertTrue("$corner em $corners",
                corners.minOf { hypot(it.first - corner.first, it.second - corner.second) } < 2)
            // The object is found again near where it was before.
            assertEquals(4, edges.find(scene, 320.0 to 240.0, corners.map { it.first + 8 to it.second - 6 })?.corners?.size)
        }
    }

    /** Same way as the counter of pieces: the contrast finds the clips and the model confirms each one. */
    @Test fun paperClipsAreCountedAndConfirmedOnTheDevice() {
        val picture = Bitmap.createBitmap(400, 500, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture).apply { drawColor(Color.rgb(90, 90, 88)) }
        val wire = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(205, 205, 200); style = Paint.Style.STROKE; strokeWidth = 3f; strokeJoin = Paint.Join.ROUND }
        val clip = Path().apply {
            moveTo(-40f, -18f)
            for ((x, y) in listOf(25f to -18f, 55f to 0f, 25f to 18f, -53f to 18f, -55f to -15f, 12f to -12f, 24f to 0f, 12f to 11f, -42f to 13f)) lineTo(x, y)
        }
        for ((x, y, turn) in listOf(Triple(130f, 90f, -35f), Triple(230f, 210f, -28f), Triple(110f, 300f, 0f), Triple(290f, 390f, 178f))) {
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(turn)
            canvas.drawPath(clip, wire)
            canvas.restore()
        }
        val pixels = IntArray(400 * 500).also { picture.getPixels(it, 0, 400, 0, 0, 400, 500) }
        val clips = PieceFinder.find(pixels, 400, 500)
        assertEquals(4, clips.size)
        EdgeModel(InstrumentationRegistry.getInstrumentation().targetContext).use { model ->
            val scene = PixelPicture(400, 500, pixels)
            val inspector = PieceInspector { region, touch -> model.mask(scene, region, touch) }
            assertEquals(List(4) { PieceLook.Confirmed }, clips.map { inspector.look(400, 500, it) })
        }
    }

    @Test fun anEmptyTableHasNoObject() {
        EdgeModel(InstrumentationRegistry.getInstrumentation().targetContext).use { model ->
            val scene = picture(withSheet = false)
            assertNull(EdgeCorners { region, touch -> model.mask(scene, region, touch) }.find(scene, 320.0 to 240.0))
        }
    }
}
