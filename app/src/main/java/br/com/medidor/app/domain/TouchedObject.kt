package br.com.medidor.app.domain

import kotlin.math.floor

/** The thing at a touched point of an image, as the segmentation model outlines it. */
internal class TouchedObject private constructor(
    private val view: PieceModelView, private val width: Int, private val height: Int,
    private val cells: BooleanArray, private val size: Int
) {
    /** Part of the image that it takes. */
    val share get() = size / cells.size.toDouble()
    /** It fits in the image, except perhaps for one side. */
    val whole: Boolean
        get() {
            fun touches(count: Int, inside: (Int) -> Boolean) = (0 until count).count(inside) > count * ON_BORDER
            return listOf(touches(width) { has(it, 0) }, touches(width) { has(it, height - 1) },
                touches(height) { has(0, it) }, touches(height) { has(width - 1, it) }).count { it } <= 1
        }

    fun contains(x: Double, y: Double) = view.cellOf(x, y).let { has(it.first, it.second) }

    /** The point is on the thing or on its outline. */
    fun reaches(x: Double, y: Double): Boolean {
        val (column, row) = view.cellOf(x, y)
        return AROUND.any { (dx, dy) -> has(column + dx, row + dy) }
    }

    private fun has(x: Int, y: Int) = x in 0 until width && y in 0 until height && cells[y * width + x]

    companion object {
        /** The outline of the model is only this close to the edge, in cells of its answer. */
        private const val REACH = 3
        private val AROUND = listOf(0 to 0) + (0 until 8).map {
            val turn = it * Math.PI / 4
            Math.round(Math.cos(turn) * REACH).toInt() to Math.round(Math.sin(turn) * REACH).toInt()
        }
        /** Below this the model is guessing. It asks for less than counting does, because here a person points at the thing. */
        private const val LEAST_QUALITY = .6
        private const val LEAST_CELLS = 25
        /** Part of a side of the image that the thing has to take to go on beyond it. */
        private const val ON_BORDER = .08
        /** Something larger is the floor or the wall seen from very near, and all the edges are on it anyway. */
        private const val LARGEST = .9

        /** [ask] answers about a point of the input of the model, after it has seen an image of [width] by [height]. */
        fun find(width: Int, height: Int, x: Double, y: Double, ask: (PlanPixel) -> List<PieceAnswer>): TouchedObject? {
            val view = PieceModelView(width, height)
            // Who touches a face of the box means the box: the largest answer that makes sense.
            return ask(view.toModel(PlanPixel(x, y))).filter { it.quality >= LEAST_QUALITY }
                .mapNotNull { of(it, view, view.cellOf(x, y)) }.filter { it.share <= LARGEST }.maxByOrNull { it.size }
        }

        private fun of(answer: PieceAnswer, view: PieceModelView, touched: Pair<Int, Int>): TouchedObject? {
            val width = view.usedWidth / PieceModelView.CELL
            val height = view.usedHeight / PieceModelView.CELL
            val at = touched.second.coerceIn(0, height - 1) * width + touched.first.coerceIn(0, width - 1)
            val inside = BooleanArray(width * height) { answer.values[it / width * answer.width + it % width] > 0 }
            if (!inside[at]) return null
            val part = PieceSegmentation.components(inside, width, height).firstOrNull { at in it } ?: return null
            if (part.size < LEAST_CELLS) return null
            val cells = BooleanArray(inside.size)
            for (cell in part) cells[cell] = true
            return TouchedObject(view, width, height, cells, part.size)
        }

        private fun PieceModelView.cellOf(x: Double, y: Double): Pair<Int, Int> =
            toModel(PlanPixel(x, y)).let { floor(it.x / PieceModelView.CELL).toInt() to floor(it.y / PieceModelView.CELL).toInt() }
    }
}
