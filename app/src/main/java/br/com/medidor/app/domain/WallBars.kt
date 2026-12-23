package br.com.medidor.app.domain

/** A straight, almost horizontal band of ink, in pixels. [offset] is its center line in the middle and [slope] how it leans. */
internal data class WallBar(val offset: Double, val start: Int, val end: Int, val thickness: Double, val slope: Double = 0.0) {
    val length: Int get() = end - start
    fun offsetAt(x: Double) = offset + slope * (x - (start + end) / 2.0)
}

internal object WallBars {
    /**
     * Bands at least [minLength] long, whatever crosses them. Each pixel belongs to the direction in which
     * the ink goes further, so a thick wall seen from its side is not mistaken for many short bands.
     */
    fun find(mask: PlanRaster, minLength: Int, certainLength: Int): List<WallBar> {
        val across = columnRuns(mask)
        val bands = mutableListOf<Band>()
        var previous = emptyList<Pair<IntRange, Band>>()
        for (y in 0 until mask.height) {
            val row = rowRuns(mask, y, minLength).filter { run ->
                val length = run.last - run.first + 1
                length >= certainLength || run.count { across[y * mask.width + it] <= 2 * length } * 2 >= length
            }
            previous = row.map { run ->
                val touching = previous.filter { it.first.first <= run.last && run.first <= it.first.last }
                    .map { it.second.root }.distinct()
                val band = touching.firstOrNull() ?: Band().also { bands += it }
                touching.drop(1).forEach { it.joinTo(band) }
                band.add(run, y)
                run to band
            }
        }
        return bands.filter { it.root === it }.map { it.bar() }
    }

    /** The usual thickness of what is drawn in [mask], in pixels: the shorter way across each one of its pixels. */
    fun thickness(mask: PlanRaster): Double {
        val across = columnRuns(mask)
        val along = columnRuns(mask.turned())
        val sizes = IntArray(maxOf(mask.width, mask.height) + 1)
        for (y in 0 until mask.height) for (x in 0 until mask.width)
            minOf(across[y * mask.width + x], along[x * mask.height + y]).let { if (it > 0) sizes[it]++ }
        val half = sizes.sum() / 2
        if (half == 0) return 0.0
        var sum = 0
        return sizes.indexOfFirst { sum += it; sum > half }.toDouble()
    }

    private class Band {
        private var parent: Band? = null
        val root: Band get() = parent?.root ?: this
        private var area = 0.0
        private var sumY = 0.0
        private var sumX = 0.0
        private var sumXX = 0.0
        private var sumXY = 0.0
        private var start = Int.MAX_VALUE
        private var end = Int.MIN_VALUE

        fun add(run: IntRange, y: Int) {
            val count = (run.last - run.first + 1).toDouble()
            val middle = (run.first + run.last + 1) / 2.0
            area += count
            sumY += count * (y + .5)
            sumX += count * middle
            sumXX += count * (middle * middle + count * count / 12)
            sumXY += count * middle * (y + .5)
            start = minOf(start, run.first)
            end = maxOf(end, run.last + 1)
        }

        fun joinTo(other: Band) {
            parent = other
            other.area += area
            other.sumY += sumY
            other.sumX += sumX
            other.sumXX += sumXX
            other.sumXY += sumXY
            other.start = minOf(start, other.start)
            other.end = maxOf(end, other.end)
        }

        fun bar(): WallBar {
            val spread = sumXX - sumX * sumX / area
            val slope = if (spread > 0) (sumXY - sumX * sumY / area) / spread else 0.0
            return WallBar(sumY / area + slope * ((start + end) / 2.0 - sumX / area), start, end, area / (end - start), slope)
        }
    }

    private fun rowRuns(mask: PlanRaster, y: Int, minLength: Int): List<IntRange> {
        val runs = mutableListOf<IntRange>()
        var start = -1
        for (x in 0..mask.width) {
            val on = x < mask.width && mask[x, y] != 0
            if (on && start < 0) start = x
            if (!on && start >= 0) {
                if (x - start >= minLength) runs += start until x
                start = -1
            }
        }
        return runs
    }

    /** For each pixel, how far the ink goes up and down without a break. */
    private fun columnRuns(mask: PlanRaster): IntArray {
        val result = IntArray(mask.width * mask.height)
        for (x in 0 until mask.width) {
            var y = 0
            while (y < mask.height) {
                val start = y
                while (y < mask.height && mask[x, y] != 0) y++
                for (row in start until y) result[row * mask.width + x] = y - start
                if (y == start) y++
            }
        }
        return result
    }
}
