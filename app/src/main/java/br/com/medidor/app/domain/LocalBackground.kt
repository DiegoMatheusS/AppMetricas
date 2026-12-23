package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max

/**
 * Color of the table around each part of the picture. It follows light that changes slowly, dirt
 * and texture, and passes under thin or hollow pieces, because it is learned in small cells that
 * grow from the border of the picture while the color changes little between neighbors.
 */
internal class LocalBackground private constructor(
    private val width: Int, private val cell: Int, private val columns: Int, private val rows: Int,
    private val low: Array<IntArray>, private val high: Array<IntArray>,
    /** Cells that show the table, not a piece. */
    private val table: BooleanArray
) {
    /** How far a pixel is from every color the table has around it, in the channel that differs the most. */
    fun difference(pixel: Int, x: Int, y: Int): Int {
        val at = cellAt(x, y)
        var most = 0
        for (channel in 0..2) {
            val value = (pixel ushr (16 - channel * 8)) and 255
            most = max(most, max(low[channel][at] - value, value - high[channel][at]))
        }
        return most
    }

    fun isTable(x: Int, y: Int): Boolean = table[cellAt(x, y)]

    private fun cellAt(x: Int, y: Int) = (y / cell).coerceAtMost(rows - 1) * columns + (x / cell).coerceAtMost(columns - 1)

    companion object {
        /** Cells along the longer side of the picture. */
        private const val CELLS = 40
        /** The table may change more than expected between neighbor cells, so larger steps are tried in this order. */
        private val STEPS = listOf(1.0, 1.5, 2.25)
        /** A surface that covers this much of the border is also part of the table. */
        private const val SHARE_OF_BORDER = .2
        private const val ENOUGH_BORDER = .35

        /** [step]: largest change between neighbor cells of an ordinary table. */
        fun of(pixels: IntArray, width: Int, height: Int, step: Double): LocalBackground {
            require(width >= 8 && height >= 8 && pixels.size == width * height)
            val cell = (max(width, height) / CELLS).coerceAtLeast(2)
            val columns = max(1, width / cell)
            val rows = max(1, height / cell)
            val color = medians(pixels, width, height, cell, columns, rows)
            val table = STEPS.firstNotNullOfOrNull { times ->
                table(color, columns, rows, step * times, ENOUGH_BORDER)
            } ?: table(color, columns, rows, step * STEPS.last(), 0.0)!!
            val low = Array(3) { IntArray(columns * rows) }
            val high = Array(3) { IntArray(columns * rows) }
            spread(color, table, columns, rows, low, high)
            return LocalBackground(width, cell, columns, rows, low, high, table)
        }

        private fun medians(pixels: IntArray, width: Int, height: Int, cell: Int, columns: Int, rows: Int): Array<IntArray> {
            val color = Array(3) { IntArray(columns * rows) }
            val count = IntArray(256)
            for (row in 0 until rows) for (column in 0 until columns) for (channel in 0..2) {
                count.fill(0)
                // The last cell also takes the pixels left over at the border.
                val right = if (column == columns - 1) width else (column + 1) * cell
                val bottom = if (row == rows - 1) height else (row + 1) * cell
                for (y in row * cell until bottom) for (x in column * cell until right)
                    count[(pixels[y * width + x] ushr (16 - channel * 8)) and 255]++
                var half = (right - column * cell) * (bottom - row * cell) / 2
                var value = 0
                while (half >= count[value]) half -= count[value++]
                color[channel][row * columns + column] = value
            }
            return color
        }

        /** Null when no surface covers [enough] of the border. */
        private fun table(color: Array<IntArray>, columns: Int, rows: Int, step: Double, enough: Double): BooleanArray? {
            val group = IntArray(columns * rows) { -1 }
            val queue = IntArray(group.size)
            val borderOf = mutableListOf<Int>()
            for (start in group.indices) {
                if (group[start] >= 0) continue
                val name = borderOf.size
                var border = 0
                var head = 0
                var tail = 1
                queue[0] = start
                group[start] = name
                while (head < tail) {
                    val at = queue[head++]
                    val x = at % columns
                    val y = at / columns
                    if (x == 0 || y == 0 || x == columns - 1 || y == rows - 1) border++
                    fun visit(next: Int) {
                        if (group[next] < 0 && color.all { abs(it[next] - it[at]) <= step }) {
                            group[next] = name
                            queue[tail++] = next
                        }
                    }
                    if (x > 0) visit(at - 1)
                    if (x < columns - 1) visit(at + 1)
                    if (y > 0) visit(at - columns)
                    if (y < rows - 1) visit(at + columns)
                }
                borderOf += border
            }
            val total = borderOf.sum()
            val largest = borderOf.max()
            if (largest < total * enough) return null
            return BooleanArray(group.size) { borderOf[group[it]].let { border -> border == largest || border >= total * SHARE_OF_BORDER } }
        }

        /** Range of colors of the table around each cell; under a piece, the range of the nearest cells. */
        private fun spread(color: Array<IntArray>, table: BooleanArray, columns: Int, rows: Int, low: Array<IntArray>, high: Array<IntArray>) {
            var known = BooleanArray(table.size)
            fun around(at: Int, use: (Int) -> Unit) {
                for (y in max(0, at / columns - 1)..minOf(rows - 1, at / columns + 1))
                    for (x in max(0, at % columns - 1)..minOf(columns - 1, at % columns + 1)) use(y * columns + x)
            }
            for (at in table.indices) for (channel in 0..2) {
                var least = 256
                var most = -1
                around(at) { if (table[it]) { least = minOf(least, color[channel][it]); most = max(most, color[channel][it]) } }
                low[channel][at] = least
                high[channel][at] = most
                known[at] = most >= 0
            }
            while (known.any { !it }) {
                val next = known.copyOf()
                for (at in known.indices) if (!known[at]) {
                    var count = 0
                    val sums = IntArray(6)
                    around(at) {
                        if (known[it]) {
                            count++
                            for (channel in 0..2) { sums[channel] += low[channel][it]; sums[3 + channel] += high[channel][it] }
                        }
                    }
                    if (count > 0) {
                        next[at] = true
                        for (channel in 0..2) { low[channel][at] = sums[channel] / count; high[channel][at] = sums[3 + channel] / count }
                    }
                }
                known = next
            }
        }
    }
}
