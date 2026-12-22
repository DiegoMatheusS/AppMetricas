package br.com.medidor.app.domain

import java.text.NumberFormat
import java.util.Locale

/** Scanner results in Brazilian format, never finer than what the camera supports. */
object ScanText {
    private val locale = Locale.forLanguageTag("pt-BR")

    fun length(meters: Double): String =
        if (meters >= 1) "${number(meters, 2)} m" else "${Math.round(meters * 100)} cm"

    fun area(squareMeters: Double): String = "${number(squareMeters, 1)} m²"
    fun volume(cubicMeters: Double): String = "${number(cubicMeters, 1)} m³"

    fun summary(box: ObjectBox): String =
        "${length(box.length)} × ${length(box.width)} × ${length(box.height)}"

    fun summary(room: RoomShape): String =
        "Piso ${area(room.floorArea)} · Altura ${length(room.height)}"

    fun summary(opening: RoomOpening): String =
        "${opening.type.label}: ${length(opening.width)} × ${length(opening.height)}"

    /** How many doors and windows there are, such as "1 porta e 2 janelas"; null when there are none. */
    fun count(openings: List<RoomOpening>): String? = OpeningType.entries.mapNotNull { type ->
        val count = openings.count { it.type == type }
        if (count == 0) null else "$count ${type.label.lowercase(locale)}${if (count > 1) "s" else ""}"
    }.takeIf { it.isNotEmpty() }?.joinToString(" e ")

    private fun number(value: Double, digits: Int): String = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(value)
}
