package br.com.medidor.app.domain

/** Position on the paper in millimeters, from the upper-left corner. */
data class SheetPoint(val x: Double, val y: Double)

enum class SheetTone { INK, SOFT, FAINT, ACCENT }
enum class SheetAlign { LEFT, CENTER, RIGHT }

/** What is printed, independent of the PDF library, so that the layout can be tested. Sizes are in millimeters. */
sealed interface SheetMark {
    data class Line(
        val points: List<SheetPoint>, val width: Double, val tone: SheetTone = SheetTone.INK,
        val closed: Boolean = false, val dashed: Boolean = false
    ) : SheetMark

    data class Fill(val points: List<SheetPoint>, val tone: SheetTone = SheetTone.INK) : SheetMark

    /** [at] is halfway up the text, on the side given by [align]; [angle] turns it around that point, in degrees. */
    data class Caption(
        val text: String, val at: SheetPoint, val size: Double, val bold: Boolean = false,
        val tone: SheetTone = SheetTone.INK, val align: SheetAlign = SheetAlign.CENTER, val angle: Double = 0.0
    ) : SheetMark
}

data class SheetPage(val width: Double, val height: Double, val marks: List<SheetMark>) {
    companion object {
        const val A4_SHORT = 210.0
        const val A4_LONG = 297.0
        const val MARGIN = 10.0

        /** Generous estimate for the usual sans-serif fonts, enough to decide whether a text fits. */
        fun textWidth(text: String, size: Double, bold: Boolean = false) = text.length * size * if (bold) .65 else .58

        /** Adds "Página 2 de 5" below the frame of every page. */
        fun numbered(pages: List<SheetPage>): List<SheetPage> = pages.mapIndexed { index, page ->
            page.copy(marks = page.marks + SheetMark.Caption("Página ${index + 1} de ${pages.size}",
                SheetPoint(page.width - MARGIN, page.height - MARGIN / 2), 2.4, tone = SheetTone.SOFT, align = SheetAlign.RIGHT))
        }
    }
}
