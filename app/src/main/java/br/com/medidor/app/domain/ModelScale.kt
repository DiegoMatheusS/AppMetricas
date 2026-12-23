package br.com.medidor.app.domain

/** Sizes of the model in AR, as the scales written on architecture drawings: 50 stands for 1:50. */
internal object ModelScale {
    private val all = listOf(1, 2, 5, 10, 20, 25, 50, 75, 100, 200, 500)

    /** Fits on a table and still leaves room to walk around it. */
    private const val TABLE_METERS = .5

    /** For a table, whose size the app does not know. Never larger than 1:10, a size that is easy to see at once. */
    fun forTable(groundSideMeters: Double): Int =
        all.firstOrNull { it >= 10 && groundSideMeters / it <= TABLE_METERS } ?: all.last()

    /** The next scale of the list; two fingers can leave the model between two of them. */
    fun larger(current: Double): Double? = all.lastOrNull { it < current - SAME }?.toDouble()

    fun smaller(current: Double): Double? = all.firstOrNull { it > current + SAME }?.toDouble()

    private const val SAME = 1e-6
}
