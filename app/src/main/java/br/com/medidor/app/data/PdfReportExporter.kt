package br.com.medidor.app.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import br.com.medidor.app.domain.SheetAlign
import br.com.medidor.app.domain.SheetMark
import br.com.medidor.app.domain.SheetPage
import br.com.medidor.app.domain.SheetPoint
import br.com.medidor.app.domain.SheetTone
import java.io.OutputStream
import kotlin.math.roundToInt

/** Writes pages already laid out in millimeters to a PDF, without a network and with nothing added. */
object PdfReportExporter {
    /** A PDF point is 1/72 of an inch. */
    private const val POINTS = (72 / 25.4).toFloat()

    fun write(pages: List<SheetPage>, target: OutputStream): Int = target.use { output ->
        val document = PdfDocument()
        try {
            pages.forEachIndexed { index, sheet ->
                val size = PdfDocument.PageInfo.Builder((sheet.width * POINTS).roundToInt(), (sheet.height * POINTS).roundToInt(),
                    index + 1).create()
                val page = document.startPage(size)
                page.canvas.scale(POINTS, POINTS)
                sheet.marks.forEach { draw(page.canvas, it) }
                document.finishPage(page)
            }
            document.writeTo(output)
            output.flush()
            pages.size
        } finally { document.close() }
    }

    private fun draw(canvas: Canvas, mark: SheetMark) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (mark) {
            is SheetMark.Fill -> {
                paint.color = color(mark.tone)
                canvas.drawPath(path(mark.points, closed = true), paint)
            }
            is SheetMark.Line -> {
                paint.color = color(mark.tone)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = mark.width.toFloat()
                if (mark.dashed) paint.pathEffect = DashPathEffect(floatArrayOf(1.2f, .8f), 0f)
                canvas.drawPath(path(mark.points, mark.closed), paint)
            }
            is SheetMark.Caption -> {
                paint.color = color(mark.tone)
                paint.typeface = if (mark.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                // Letters laid out at a few pixels lose precision, so they are measured large and drawn small.
                paint.textSize = LETTERS
                paint.isSubpixelText = true
                paint.textAlign = when (mark.align) {
                    SheetAlign.LEFT -> Paint.Align.LEFT
                    SheetAlign.CENTER -> Paint.Align.CENTER
                    SheetAlign.RIGHT -> Paint.Align.RIGHT
                }
                canvas.save()
                canvas.translate(mark.at.x.toFloat(), mark.at.y.toFloat())
                canvas.rotate(mark.angle.toFloat())
                val scale = (mark.size / LETTERS).toFloat()
                canvas.scale(scale, scale)
                canvas.drawText(mark.text, 0f, LETTERS * .36f, paint)
                canvas.restore()
            }
        }
    }

    private const val LETTERS = 100f

    private fun path(points: List<SheetPoint>, closed: Boolean) = Path().apply {
        points.forEachIndexed { index, (x, y) ->
            if (index == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
        }
        if (closed) close()
    }

    private fun color(tone: SheetTone) = when (tone) {
        SheetTone.INK -> Color.rgb(20, 37, 31)
        SheetTone.SOFT -> Color.rgb(95, 107, 101)
        SheetTone.FAINT -> Color.rgb(200, 208, 203)
        SheetTone.ACCENT -> Color.rgb(15, 122, 110)
    }
}
