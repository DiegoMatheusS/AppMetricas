package br.com.medidor.app.domain

/** Sizes of the model in AR, as the scales written on architecture drawings: 50 stands for 1:50. */
internal object ModelScale {
    private val all = listOf(1, 2, 5, 10, 20, 25, 50, 75, 100, 200, 500)

    /** Fits on a table and still leaves room to walk around it. */
    private const val TABLE_METERS = .5

    /** For a table, whose size the app does not know. Never larger than 1:10, a size that is easy to see at once. */
    fun forTable(groundSideMeters: Double): Int =
        all.firstOrNull { it >= 10 && groundSideMeters / it <= TABLE_METERS } ?: all.last()

    fun larger(current: Int): Int? = all.lastOrNull { it < current }

    fun smaller(current: Int): Int? = all.firstOrNull { it > current }
}
