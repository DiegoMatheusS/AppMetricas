package br.com.medidor.app.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.domain.PieceFinder
import br.com.medidor.app.domain.PieceSearch
import br.com.medidor.app.domain.PixelPicture
import br.com.medidor.app.domain.PlanPixel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The counter of pieces and its models have to work inside the installed app. */
@RunWith(AndroidJUnit4::class)
class PieceModelTest {
    private val width = 600
    private val height = 800
    private val clips = listOf(PlanPixel(130.0, 110.0) to -35f, PlanPixel(300.0, 170.0) to -28f, PlanPixel(140.0, 290.0) to 0f, PlanPixel(460.0, 110.0) to 60f)
    /** Three of them touch. */
    private val coins = listOf(PlanPixel(200.0, 520.0), PlanPixel(290.0, 520.0), PlanPixel(245.0, 598.0), PlanPixel(430.0, 480.0))

    private fun table(): IntArray {
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture).apply { drawColor(Color.rgb(96, 92, 86)) }
        val wire = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(205, 205, 200); style = Paint.Style.STROKE; strokeWidth = 4f; strokeJoin = Paint.Join.ROUND }
        val clip = Path().apply {
            moveTo(-40f, -18f)
            for ((x, y) in listOf(25f to -18f, 55f to 0f, 25f to 18f, -53f to 18f, -55f to -15f, 12f to -12f, 24f to 0f, 12f to 11f, -42f to 13f)) lineTo(x, y)
        }
        for ((place, turn) in clips) {
            canvas.save()
            canvas.translate(place.x.toFloat(), place.y.toFloat())
            canvas.rotate(turn)
            canvas.scale(1.3f, 1.3f)
            // The pointed end is longer, so this puts the middle of the clip in its place.
            canvas.translate(6.5f, 0f)
            canvas.drawPath(clip, wire)
            canvas.restore()
        }
        for (place in coins) for ((radius, color) in listOf(45f to Color.rgb(120, 90, 45), 42f to Color.rgb(190, 150, 80), 28f to Color.rgb(205, 170, 100)))
            canvas.drawCircle(place.x.toFloat(), place.y.toFloat(), radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        return IntArray(width * height).also { picture.getPixels(it, 0, width, 0, 0, width, height) }
    }

    @Test fun differentPiecesAreFoundAndSeparatedOnTheDevice() {
        val pixels = table()
        PieceModel(InstrumentationRegistry.getInstrumentation().targetContext).use { model ->
            model.warmUp()
            model.look(PixelPicture(width, height, pixels))
            val search = PieceSearch(pixels, width, height, PieceFinder.find(pixels, width, height), ask = model::ask)
            while (!search.overviewDone) search.advance(1)
            val found = search.pieces()
            assertEquals(clips.size + coins.size, found.size)
            for (place in clips.map { it.first } + coins)
                assertTrue("$place em ${found.map { it.center }}", found.any { it.contains(place) && it.center.distanceTo(place) < 6 })
        }
    }

    @Test fun thePieceUnderTheFingerIsFoundWithOneQuestion() {
        val pixels = table()
        PieceModel(InstrumentationRegistry.getInstrumentation().targetContext).use { model ->
            model.look(PixelPicture(width, height, pixels))
            val search = PieceSearch(pixels, width, height, emptyList(), first = PlanPixel(430.0, 490.0), ask = model::ask)
            search.advance(1)
            assertNotNull(search.touchedPiece())
        }
    }
}
