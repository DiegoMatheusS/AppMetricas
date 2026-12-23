package br.com.medidor.app.domain

/** A line of text on a plan. [upward]: written along a wall that goes up, to be read from the right side of the sheet. */
internal data class PlanText(val text: String, val at: PlanPoint, val upward: Boolean = false)

/** What a text of a plan tells about its sizes. */
internal sealed interface PlanNote {
    /** Written on a dimension line. */
    data class Length(val meters: Double) : PlanNote
    /** Of the room where it is written, between the faces of its walls. */
    data class Area(val squareMeters: Double) : PlanNote
    data class Perimeter(val meters: Double) : PlanNote
    /** Beside a door or window: "P2 80x210", "J4", "1.51x1.21/1.00". Sizes are null when only the code is there. */
    data class Opening(val type: OpeningType, val width: Double? = null, val height: Double? = null, val sill: Double? = null) : PlanNote
}

/** The way architects write sizes, with some patience for what the reading of a photo gets wrong. */
internal object PlanNotes {
    private const val NUMBER = """(\d{1,3}\.\d{1,2}|\.\d{2}|\d{2,3})"""
    /** "P" is a "porta" and "J" a "janela". */
    private val CODE = Regex("""^[^\w.]*([PJ])[ -]?\d{1,2}(?![\d.:])""")
    /** The space between the code and the size is easily lost, and so is a thin "J": "P170x210" is the door P1. */
    private val GLUED = Regex("""^[^\w.]*(?:[PJ][ -]?\d(?=\d{2,3}\s*[xX×*]\s*\d{2,3})|\d(?=\d{3}\s*[xX×*]\s*\d{2,3}))""")
    private val SIZE = Regex("""(?<![\d.])$NUMBER\s*[xX×*]\s*$NUMBER(?:\s*c?m)?(?:\s*/\s*$NUMBER)?""")
    private val AREA = Regex("""(\d{1,3}\.\d{1,2})\s*m\s*[²2?*z]""")
    private val PERIMETER = Regex("""P\s*[:=]\s*(\d{1,3}\.\d{1,2})\s*m""")
    private val LENGTH = Regex("""^[^\w.]*(\d{0,2}\.\d{2,3}|\d{3,4})\s*(?:c?m)?[^\w]*$""")
    private val WIDTHS = .4..6.0
    private val HEIGHTS = .3..3.0
    private val LENGTHS = .5..80.0
    /** Meters. Nobody walks through anything lower, and hardly any window is this high. */
    private const val LOWEST_DOOR = 1.9

    fun read(text: String): List<PlanNote> {
        val line = text.trim().replace(',', '.')
        PERIMETER.find(line)?.let { return listOf(PlanNote.Perimeter(it.number(1))) + areas(line) }
        areas(line).takeIf { it.isNotEmpty() }?.let { return it }
        opening(line)?.let { return listOf(it) }
        val length = LENGTH.find(line)?.let { size(it.groupValues[1]) }
        return listOfNotNull(length?.takeIf { it in LENGTHS }?.let(PlanNote::Length))
    }

    private fun areas(line: String) = AREA.findAll(line).map { PlanNote.Area(it.number(1)) }.filter { it.squareMeters >= 1 }.toList()

    private fun opening(line: String): PlanNote.Opening? {
        val glued = GLUED.find(line)
        if (glued != null) return opening(glued.value + " " + line.substring(glued.range.last + 1))
        val code = CODE.find(line)?.let { if (it.groupValues[1] == "P") OpeningType.DOOR else OpeningType.WINDOW }
        val sizes = SIZE.find(line)?.let { match -> match.groupValues.drop(1).map { if (it.isEmpty()) null else size(it) } }
            ?.takeIf { (width, height) -> width!! in WIDTHS && height!! in HEIGHTS }
        val (width, height, sill) = sizes ?: return code?.let { PlanNote.Opening(it) }
        return PlanNote.Opening(code ?: if (sill == null && height!! >= LOWEST_DOOR) OpeningType.DOOR else OpeningType.WINDOW, width, height, sill)
    }

    private fun MatchResult.number(group: Int) = groupValues[group].toDouble()

    /** Without a decimal point it is in centimeters. */
    private fun size(text: String) = text.toDouble().let { if ('.' in text) it else it / 100 }
}
