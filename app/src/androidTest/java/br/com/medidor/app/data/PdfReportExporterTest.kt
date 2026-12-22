package br.com.medidor.app.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanWall
import br.com.medidor.app.domain.ReportContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Opens the file that the person receives, instead of trusting that it was written. */
@RunWith(AndroidJUnit4::class)
class PdfReportExporterTest {
    @Test fun thePlanIsPrintedAtItsRealScale() {
        fun wall(ax: Float, ay: Float, bx: Float, by: Float) = PlanWall(PlanPoint(ax, ay), PlanPoint(bx, by))
        // 8 m by 8 m on an image that is 10 m wide: at 1:50 the walls are 160 mm apart.
        val floor = PlanFloor("Térreo", imageWidth = 1000, imageHeight = 1000, knownMeters = 10.0,
            referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f), walls = listOf(
                wall(.1f, .1f, .9f, .1f), wall(.9f, .1f, .9f, .9f), wall(.9f, .9f, .1f, .9f), wall(.1f, .9f, .1f, .1f)))
        val pages = ReportContent.architect("Casa", ArchitectPlan(listOf(floor)), "22/12/2026")
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "planta-teste.pdf")
        try {
            assertEquals(2, PdfReportExporter.write(pages, file.outputStream()))
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                assertEquals(2, renderer.pageCount)
                renderer.openPage(0).use { page ->
                    assertEquals("A4 em pontos", 595, page.width)
                    assertEquals(842, page.height)
                    val image = Bitmap.createBitmap(1050, 1485, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                    page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    // Five pixels per millimeter. Halfway down the building only the side walls and the frame are dark.
                    val row = ((297 - 22) / 2.0 * 5).toInt() + 100
                    val dark = (75 until 975).filter { Color.luminance(image.getPixel(it, row)) < .1f }
                    assertEquals("Distância entre as faces de fora", 162.8 * 5, (dark.last() - dark.first() + 1).toDouble(), 3.0)
                    assertTrue("O meio da sala fica livre", dark.none { it in 200..850 })
                    image.recycle()
                }
            }
        } finally { file.delete() }
    }
}
