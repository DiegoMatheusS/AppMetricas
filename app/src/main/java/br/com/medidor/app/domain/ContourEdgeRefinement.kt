package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

/**
 * Moves the corners of a contour found in a reduced frame onto the real edges of the full
 * camera image. Each side is fitted to the brightness step it follows, with subpixel precision,
 * and each corner becomes the intersection of its two sides. Sides without a clear straight
 * step (curves, blur, low contrast) keep the original contour instead of inventing an edge.
 *
 * Coordinates are continuous image pixels: the center of pixel (0, 0) is (0.5, 0.5).
 */
internal object ContourEdgeRefinement {
    private const val MAX_SAMPLES = 48
    private const val MIN_SAMPLES = 8
    private const val MIN_STEP = 8.0
    private const val INLIER_PIXELS = 1.0
    private const val MIN_INLIERS = .6
    private const val MIN_CORNER_SINE = .25
    private const val NEIGHBOURS = 4

    private class Line(val x: Double, val y: Double, val dx: Double, val dy: Double)

    /** The reduced contour is usually within two and a half of its own pixels of the edge. */
    fun searchRadius(imageWidth: Int, reducedWidth: Int): Double =
        (2.5 * imageWidth / reducedWidth.coerceAtLeast(1)).coerceIn(3.0, 24.0)

    fun refine(
        corners: List<Pair<Double, Double>>, width: Int, height: Int, searchRadius: Double,
        luma: (x: Int, y: Int) -> Int
    ): List<Pair<Double, Double>> {
        if (corners.size !in 3..12 || width < 8 || height < 8 || !searchRadius.isFinite() || searchRadius < 1 ||
            corners.any { !it.first.isFinite() || !it.second.isFinite() }) return corners
        val fitted = corners.indices.map {
            fitSide(corners[it], corners[(it + 1) % corners.size], width, height, searchRadius, luma)
        }
        return corners.indices.map { index ->
            val original = corners[index]
            val before = (index + corners.size - 1) % corners.size
            if (fitted[before] == null && fitted[index] == null) return@map original
            val a = fitted[before] ?: side(corners[before], original) ?: return@map original
            val b = fitted[index] ?: side(original, corners[(index + 1) % corners.size]) ?: return@map original
            val sine = a.dx * b.dy - a.dy * b.dx
            if (abs(sine) < MIN_CORNER_SINE) return@map original
            val along = ((b.x - a.x) * b.dy - (b.y - a.y) * b.dx) / sine
            val x = a.x + along * a.dx
            val y = a.y + along * a.dy
            // Rounded corners legitimately move outwards; anything farther is a wrong edge.
            if (hypot(x - original.first, y - original.second) > searchRadius * 3 ||
                x < 0 || y < 0 || x > width || y > height) original else x to y
        }
    }

    /**
     * The same correction for one point of a curved contour, such as the side of a round tank.
     * [outwards] crosses the edge; neighbouring profiles are averaged to reduce the noise.
     */
    fun refinePoint(
        point: Pair<Double, Double>, outwards: Pair<Double, Double>, width: Int, height: Int, searchRadius: Double,
        luma: (x: Int, y: Int) -> Int
    ): Pair<Double, Double> {
        val size = hypot(outwards.first, outwards.second)
        if (width < 8 || height < 8 || !searchRadius.isFinite() || searchRadius < 1 || !size.isFinite() || size < 1e-9 ||
            !point.first.isFinite() || !point.second.isFinite()) return point
        val dx = outwards.first / size
        val dy = outwards.second / size
        val reach = ceil(searchRadius).toInt()
        val profile = DoubleArray(2 * reach + 3) { k ->
            val offset = k - reach - 1
            (-NEIGHBOURS..NEIGHBOURS).sumOf { across ->
                interpolate(point.first + dx * offset - dy * across, point.second + dy * offset + dx * across,
                    width, height, luma)
            } / (2 * NEIGHBOURS + 1)
        }
        val step = DoubleArray(2 * reach + 1) { profile[it + 2] - profile[it] }
        val strongest = step.maxByOrNull { if (it.isNaN()) 0.0 else abs(it) } ?: return point
        val offset = peak(step, if (strongest < 0) -1.0 else 1.0, reach) ?: return point
        return (point.first + dx * offset) to (point.second + dy * offset)
    }

    /** The same for one straight edge from [a] to [b]; null when there is no clear straight step near it. */
    fun refineEdge(
        a: Pair<Double, Double>, b: Pair<Double, Double>, width: Int, height: Int, searchRadius: Double,
        luma: (x: Int, y: Int) -> Int
    ): Pair<Pair<Double, Double>, Pair<Double, Double>>? {
        val line = fitSide(a, b, width, height, searchRadius, luma) ?: return null
        val length = hypot(b.first - a.first, b.second - a.second)
        return (line.x to line.y) to (line.x + line.dx * length to line.y + line.dy * length)
    }

    private fun side(a: Pair<Double, Double>, b: Pair<Double, Double>): Line? {
        val length = hypot(b.first - a.first, b.second - a.second)
        if (length < 1e-6) return null
        return Line(a.first, a.second, (b.first - a.first) / length, (b.second - a.second) / length)
    }

    private fun fitSide(
        a: Pair<Double, Double>, b: Pair<Double, Double>, width: Int, height: Int, radius: Double,
        luma: (Int, Int) -> Int
    ): Line? {
        val base = side(a, b) ?: return null
        val length = hypot(b.first - a.first, b.second - a.second)
        // Stay away from the corners, where the neighbouring side is also within reach.
        val margin = maxOf(length * .1, minOf(radius, length * .25))
        val usable = length - 2 * margin
        val count = usable.toInt().coerceAtMost(MAX_SAMPLES)
        if (count < MIN_SAMPLES) return null
        val reach = ceil(radius).toInt()
        val steps = List(count) { index ->
            val s = margin + usable * index / (count - 1)
            val profile = DoubleArray(2 * reach + 3) { k ->
                val offset = k - reach - 1
                interpolate(base.x + base.dx * s - base.dy * offset,
                    base.y + base.dy * s + base.dx * offset, width, height, luma)
            }
            s to DoubleArray(2 * reach + 1) { profile[it + 2] - profile[it] }
        }
        // One side has a single polarity (object darker or lighter than the background).
        val polarity = if (steps.sumOf { (_, step) ->
                step.maxOf { if (it.isNaN()) 0.0 else it } + step.minOf { if (it.isNaN()) 0.0 else it } } >= 0) 1.0 else -1.0
        val found = steps.mapNotNull { (s, step) -> peak(step, polarity, reach)?.let { s to it } }
        val needed = maxOf(MIN_SAMPLES * 3 / 4, ceil(count * MIN_INLIERS).toInt())
        if (found.size < needed) return null

        // Theil-Sen tolerates outliers from texture and shadows; least squares then averages noise.
        val slopes = ArrayList<Double>()
        for (i in found.indices) for (j in i + 1 until found.size)
            slopes += (found[j].second - found[i].second) / (found[j].first - found[i].first)
        var slope = median(slopes)
        var intercept = median(found.map { it.second - slope * it.first })
        repeat(2) {
            val inliers = found.filter { abs(it.second - intercept - slope * it.first) <= INLIER_PIXELS }
            if (inliers.size < needed) return null
            val meanS = inliers.sumOf { it.first } / inliers.size
            val meanD = inliers.sumOf { it.second } / inliers.size
            val spread = inliers.sumOf { (it.first - meanS) * (it.first - meanS) }
            if (spread < 1e-6) return null
            slope = inliers.sumOf { (it.first - meanS) * (it.second - meanD) } / spread
            intercept = meanD - slope * meanS
        }
        fun at(s: Double): Pair<Double, Double> {
            val d = intercept + slope * s
            return (base.x + base.dx * s - base.dy * d) to (base.y + base.dy * s + base.dx * d)
        }
        return side(at(0.0), at(length))
    }

    /** Offset of the strongest step of the given polarity, slightly preferring the contour itself. */
    private fun peak(step: DoubleArray, polarity: Double, reach: Int): Double? {
        var best = -1
        var bestScore = 0.0
        for (index in step.indices) {
            val value = step[index] * polarity
            if (value.isNaN() || value < MIN_STEP) continue
            val score = value * (1 - .5 * abs(index - reach) / reach)
            if (score > bestScore) { best = index; bestScore = score }
        }
        // A maximum at the end of the search range is an edge that continues outside it.
        if (best <= 0 || best >= step.lastIndex) return null
        val before = step[best - 1] * polarity
        val value = step[best] * polarity
        val after = step[best + 1] * polarity
        val curvature = before - 2 * value + after
        if (curvature.isNaN()) return null
        val shift = if (curvature < -1e-9) (.5 * (before - after) / curvature).coerceIn(-1.0, 1.0) else 0.0
        return best - reach + shift
    }

    private fun interpolate(x: Double, y: Double, width: Int, height: Int, luma: (Int, Int) -> Int): Double {
        val px = x - .5
        val py = y - .5
        if (px < 0 || py < 0 || px >= width - 1 || py >= height - 1) return Double.NaN
        val left = px.toInt()
        val top = py.toInt()
        val fx = px - left
        val fy = py - top
        return (luma(left, top) * (1 - fx) + luma(left + 1, top) * fx) * (1 - fy) +
            (luma(left, top + 1) * (1 - fx) + luma(left + 1, top + 1) * fx) * fy
    }

    private fun median(values: List<Double>): Double {
        val ordered = values.sorted()
        val middle = ordered.size / 2
        return if (ordered.size % 2 == 1) ordered[middle] else (ordered[middle - 1] + ordered[middle]) / 2
    }
}
