package br.com.medidor.app.domain

import kotlin.math.max
import kotlin.math.min

/**
 * What the model answers about one point of the picture: above zero, the cell belongs to the thing
 * that is there. [quality] is how good the model thinks the answer is, up to 1.
 */
internal class PieceAnswer(val width: Int, val height: Int, val values: FloatArray, val quality: Double) {
    init { require(width > 0 && height > 0 && values.size == width * height) }
}

/** Cells of a grid over the picture that may be a piece, without holes. */
internal class PieceShape private constructor(
    private val left: Int, private val top: Int, private val width: Int,
    /** Row by row, only the box around the shape. */
    private val cells: BooleanArray,
    val quality: Double,
    /** Touches the border of the picture, so part of it may be out of sight. */
    val cut: Boolean,
    /** Found by contrast with the table, not by the model. */
    val byContrast: Boolean
) {
    private val height = cells.size / width
    val area = cells.count { it }
    /** Goes around the shape without following its hollows. */
    val outline: ConvexShape = (0 until height).flatMap { row ->
        val first = (0 until width).firstOrNull { cells[row * width + it] } ?: return@flatMap emptyList()
        val last = (0 until width).last { cells[row * width + it] }
        listOf(first to row, first to row + 1, last + 1 to row, last + 1 to row + 1)
    }.map { (x, y) -> PlanPixel(left + x.toDouble(), top + y.toDouble()) }.convexHull()
    /** Near 1 for a disc or a box, small for a ring sector or for what is left between pieces. */
    val solidity = (area / outline.area()).coerceAtMost(1.0)
    private val extent = outline.extent()
    val length get() = extent.first
    val aspect get() = extent.first / extent.second

    operator fun contains(cell: Pair<Int, Int>) = has(cell.first, cell.second)

    private fun has(x: Int, y: Int) = x - left in 0 until width && y - top in 0 until height && cells[(y - top) * width + x - left]

    /** How many cells both have. */
    fun shared(other: PieceShape): Int {
        var count = 0
        for (y in max(top, other.top) until min(top + height, other.top + other.height))
            for (x in max(left, other.left) until min(left + width, other.left + other.width)) if (has(x, y) && other.has(x, y)) count++
        return count
    }

    /** What is left of the shape when the [parts] are taken away, if it is a single compact thing. */
    fun without(parts: List<PieceShape>): PieceShape? {
        val left = BooleanArray(cells.size) { cells[it] && parts.none { part -> part.has(this.left + it % width, top + it / width) } }
        val rest = PieceSegmentation.components(left, width, height).maxByOrNull { it.size } ?: return null
        if (rest.size < LEAST_CELLS) return null
        val kept = BooleanArray(cells.size)
        for (at in rest) kept[at] = true
        return PieceShape(this.left, top, width, kept, quality, cut, byContrast).takeIf { it.solidity > COMPACT }
    }

    fun forEach(visit: (x: Int, y: Int) -> Unit) {
        for (at in cells.indices) if (cells[at]) visit(left + at % width, top + at / width)
    }

    /** Part of what is right outside the shape that belongs to one of the [others]. */
    fun surroundedBy(others: List<PieceShape>): Double {
        var around = 0
        var taken = 0
        for (y in top - RING until top + height + RING) for (x in left - RING until left + width + RING) {
            if (has(x, y) || !near(x, y)) continue
            around++
            if (others.any { it.has(x, y) }) taken++
        }
        return taken.toDouble() / max(1, around)
    }

    private fun near(x: Int, y: Int): Boolean {
        for (row in y - RING..y + RING) for (column in x - RING..x + RING) if (has(column, row)) return true
        return false
    }

    companion object {
        private const val RING = 2
        private const val COMPACT = .85
        private const val LEAST_CELLS = 25
        private const val LEAST_QUALITY = .8
        /** The edge is where the model is undecided. When being a little stricter changes the shape much, there is no real edge. */
        private const val STRICT = 1f
        private const val LEAST_STABILITY = .75
        /** Part of the answer that may be scattered away from the shape. */
        private const val SCATTERED = .2

        /** The thing under the cell [at], in the part of the [answer] with picture. Null when there is nothing clear. */
        fun of(answer: PieceAnswer, at: Pair<Int, Int>, usedWidth: Int = answer.width, usedHeight: Int = answer.height): PieceShape? {
            if (answer.quality < LEAST_QUALITY) return null
            val inside = BooleanArray(usedWidth * usedHeight)
            var strict = 0
            var loose = 0
            var total = 0
            for (y in 0 until usedHeight) for (x in 0 until usedWidth) {
                val value = answer.values[y * answer.width + x]
                if (value > STRICT) strict++
                if (value > -STRICT) loose++
                if (value > 0) { inside[y * usedWidth + x] = true; total++ }
            }
            val stability = strict.toDouble() / max(1, loose)
            if (stability < LEAST_STABILITY) return null
            val parts = PieceSegmentation.components(inside, usedWidth, usedHeight)
            val touched = at.second.coerceIn(0, usedHeight - 1) * usedWidth + at.first.coerceIn(0, usedWidth - 1)
            val part = parts.firstOrNull { inside[touched] && touched in it } ?: parts.maxByOrNull { it.size } ?: return null
            if (part.size < LEAST_CELLS || total - part.size > part.size * SCATTERED) return null
            return of(part, usedWidth, usedHeight, answer.quality * stability, byContrast = false)
        }

        /** A piece found by contrast, whose [outline] is in cells of a grid of [width] by [height]. Null when it is too small for the grid. */
        fun of(outline: ConvexShape, width: Int, height: Int, quality: Double): PieceShape? {
            val part = mutableListOf<Int>()
            for (y in max(0, outline.minOf { it.y }.toInt())..min(height - 1, outline.maxOf { it.y }.toInt()))
                for (x in max(0, outline.minOf { it.x }.toInt())..min(width - 1, outline.maxOf { it.x }.toInt()))
                    if (outline.covers(PlanPixel(x + .5, y + .5))) part += y * width + x
            return if (part.size < LEAST_CELLS / 2) null else of(part.toIntArray(), width, height, quality, byContrast = true)
        }

        private fun of(part: IntArray, width: Int, height: Int, quality: Double, byContrast: Boolean): PieceShape {
            val left = part.minOf { it % width }
            val right = part.maxOf { it % width }
            val top = part.minOf { it / width }
            val bottom = part.maxOf { it / width }
            val columns = right - left + 1
            val cells = BooleanArray(columns * (bottom - top + 1))
            for (at in part) cells[(at / width - top) * columns + at % width - left] = true
            return PieceShape(left, top, columns, cells.filled(columns), quality,
                left == 0 || top == 0 || right == width - 1 || bottom == height - 1, byContrast)
        }

        /** The same cells with the ones that they surround. */
        private fun BooleanArray.filled(width: Int): BooleanArray {
            val height = size / width
            val outside = BooleanArray(size)
            val queue = IntArray(size)
            var count = 0
            fun visit(at: Int) { if (!this[at] && !outside[at]) { outside[at] = true; queue[count++] = at } }
            for (x in 0 until width) { visit(x); visit((height - 1) * width + x) }
            for (y in 0 until height) { visit(y * width); visit(y * width + width - 1) }
            var next = 0
            while (next < count) {
                val at = queue[next++]
                if (at % width > 0) visit(at - 1)
                if (at % width < width - 1) visit(at + 1)
                if (at >= width) visit(at - width)
                if (at < size - width) visit(at + width)
            }
            return BooleanArray(size) { !outside[it] }
        }
    }
}
