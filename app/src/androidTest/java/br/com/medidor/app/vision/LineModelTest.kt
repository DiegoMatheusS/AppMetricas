package br.com.medidor.app.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.domain.ImageEdge
import br.com.medidor.app.domain.ImageEdges
import br.com.medidor.app.domain.PixelPicture
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The model that finds the straight edges and its runtime have to work inside the installed app. */
@RunWith(AndroidJUnit4::class)
class LineModelTest {
    private val width = 640
    private val height = 480
    /** Corners of the top of a box, and below them the three of its base that can be seen. */
    private val top = listOf(200f to 210f, 420f to 222f, 480f to 150f, 270f to 142f)
    private val base = listOf(206f to 350f, 414f to 372f, 470f to 280f)
    private val box = top.indices.map { top[it] to top[(it + 1) % 4] } + (0..2).map { top[it] to base[it] } + base.zipWithNext()
    /** Joints of the floor. */
    private val joints = listOf((0f to 120f) to (640f to 60f), (0f to 440f) to (640f to 330f), (60f to 0f) to (110f to 480f), (560f to 0f) to (620f to 480f))

    private fun room(): PixelPicture {
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture).apply { drawColor(Color.rgb(200, 196, 190)) }
        val joint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(130, 126, 120); strokeWidth = 4f }
        for ((a, b) in joints) canvas.drawLine(a.first, a.second, b.first, b.second, joint)
        fun face(color: Int, vararg corners: Pair<Float, Float>) = canvas.drawPath(Path().apply {
            moveTo(corners[0].first, corners[0].second)
            for ((x, y) in corners.drop(1)) lineTo(x, y)
            close()
        }, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        face(Color.rgb(178, 140, 96), top[0], top[1], top[2], top[3])
        face(Color.rgb(150, 112, 70), top[0], top[1], base[1], base[0])
        face(Color.rgb(112, 82, 50), top[1], top[2], base[2], base[1])
        return PixelPicture(width, height, IntArray(width * height).also { picture.getPixels(it, 0, width, 0, 0, width, height) })
    }

    private fun line(ends: Pair<Pair<Float, Float>, Pair<Float, Float>>) = ends.let { (a, b) ->
        ImageEdge(a.first.toDouble(), a.second.toDouble(), b.first.toDouble(), b.second.toDouble(), 1.0)
    }

    @Test fun theBoxAndTheFloorAreFoundOnTheDevice() {
        val picture = room()
        LineModel(InstrumentationRegistry.getInstrumentation().targetContext).use { model ->
            model.warmUp()
            val found = ImageEdges.find(model.lines(picture), width, height, picture::luma)
            for (real in box.map(::line)) assertTrue("$real em $found", found.any { edge ->
                fun away(x: Double, y: Double) = min(hypot(edge.ax - x, edge.ay - y), hypot(edge.bx - x, edge.by - y))
                max(away(real.ax, real.ay), away(real.bx, real.by)) < 6
            })
            val painted = (box + joints).map(::line)
            fun lies(edge: ImageEdge) = painted.any { max(abs(it.aside(edge.ax, edge.ay)), abs(it.aside(edge.bx, edge.by))) < 6 }
            assertTrue("$found", joints.map(::line).all { joint -> found.any { abs(it.turn(joint)) < .03 && abs(joint.aside(it.ax, it.ay)) < 6 } })
            assertTrue("Linhas onde não há aresta: ${found.filterNot(::lies)}", found.all(::lies))
        }
    }
}
