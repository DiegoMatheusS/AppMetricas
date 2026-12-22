package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sqrt

/** Rectangles with a standardized size that can lie next to the object in the photograph. */
internal enum class ReferenceSheet(val label: String, val longMm: Double, val shortMm: Double) {
    A4("Folha A4", 297.0, 210.0),
    CARD("Cartão", 85.60, 53.98)
}

/** Converts positions in the photograph to millimeters on the plane of the reference. */
internal sealed class PhotoScale(protected val width: Int, protected val height: Int, private val referencePixels: Double) {
    /** Position in millimeters, or null beyond the horizon of the reference plane. */
    protected abstract fun millimeters(x: Double, y: Double): Pair<Double, Double>?

    private fun at(p: NormalizedPoint) = millimeters(p.x.toDouble() * width, p.y.toDouble() * height)

    fun distance(a: NormalizedPoint, b: NormalizedPoint): Double? {
        val from = at(a) ?: return null
        val to = at(b) ?: return null
        return hypot(from.first - to.first, from.second - to.second).takeIf { it.isFinite() }
    }

    /** Area in mm². The outline must already be a valid polygon in the photograph. */
    fun area(outline: List<NormalizedPoint>): Double? {
        if (outline.size < 3) return null
        val points = outline.map { at(it) ?: return null }
        val twice = points.indices.sumOf { i ->
            val a = points[i]
            val b = points[(i + 1) % points.size]
            a.first * b.second - b.first * a.second
        }
        return (abs(twice) / 2).takeIf { it.isFinite() && it > 0 }
    }

    /** Effect of marking each end, and the reference itself, about [pixels] away from the real edge. */
    fun distanceMargin(a: NormalizedPoint, b: NormalizedPoint, pixels: Double = 1.5): Double? {
        val length = distance(a, b) ?: return null
        val start = pixelSize(a) ?: return null
        val end = pixelSize(b) ?: return null
        val reference = length * pixels * sqrt(2.0) / referencePixels
        return sqrt((start * pixels) * (start * pixels) + (end * pixels) * (end * pixels) + reference * reference)
    }

    private fun pixelSize(p: NormalizedPoint): Double? {
        val x = p.x.toDouble() * width
        val y = p.y.toDouble() * height
        val center = millimeters(x, y) ?: return null
        val right = millimeters(x + 1, y) ?: return null
        val below = millimeters(x, y + 1) ?: return null
        return maxOf(hypot(right.first - center.first, right.second - center.second),
            hypot(below.first - center.first, below.second - center.second))
    }

    private class Linear(width: Int, height: Int, pixels: Double, private val ratio: Double) : PhotoScale(width, height, pixels) {
        override fun millimeters(x: Double, y: Double) = x * ratio to y * ratio
    }

    private class Planar(width: Int, height: Int, pixels: Double, private val h: DoubleArray, private val sign: Double) :
        PhotoScale(width, height, pixels) {
        override fun millimeters(x: Double, y: Double): Pair<Double, Double>? {
            val w = (h[6] * x + h[7] * y + h[8]) * sign
            if (w < 1e-3) return null
            return (h[0] * x + h[1] * y + h[2]) * sign / w to (h[3] * x + h[4] * y + h[5]) * sign / w
        }
    }

    companion object {
        /** One known length: correct only when the photograph was taken straight from the front. */
        fun line(a: NormalizedPoint, b: NormalizedPoint, millimeters: Double, width: Int, height: Int): PhotoScale? {
            val pixels = PhotoCalibration.distancePixels(a, b, width, height)
            if (!ReferenceMarkQuality.isReadable(pixels) || !millimeters.isFinite() || millimeters <= 0) return null
            return Linear(width, height, pixels, millimeters / pixels)
        }

        /** Four corners of a known rectangle, in any order: also corrects an inclined photograph. */
        fun sheet(corners: List<NormalizedPoint>, sheet: ReferenceSheet, width: Int, height: Int): PhotoScale? {
            if (corners.size != 4 || width < 8 || height < 8) return null
            val image = ordered(corners).map { it.x.toDouble() * width to it.y.toDouble() * height }
            val turns = image.indices.map { i ->
                val a = image[i]; val b = image[(i + 1) % 4]; val c = image[(i + 2) % 4]
                (b.first - a.first) * (c.second - b.second) - (b.second - a.second) * (c.first - b.first)
            }
            if (turns.any { it <= 1.0 }) return null
            val shortest = image.indices.minOf { i ->
                val a = image[i]; val b = image[(i + 1) % 4]
                hypot(a.first - b.first, a.second - b.second)
            }
            if (!ReferenceMarkQuality.isReadable(shortest)) return null
            val candidates = listOf(sheet.longMm to sheet.shortMm, sheet.shortMm to sheet.longMm)
            val (w, h) = candidates.minBy { (w, h) -> squareness(image, w, h, width, height) }
            val target = rectangle(w, h)
            val matrix = homography(image, target) ?: return null
            val sign = if (matrix[6] * image[0].first + matrix[7] * image[0].second + matrix[8] >= 0) 1.0 else -1.0
            return Planar(width, height, shortest, matrix, sign)
        }

        /** Clockwise on screen, starting anywhere. */
        fun ordered(corners: List<NormalizedPoint>): List<NormalizedPoint> {
            val cx = corners.map { it.x }.average()
            val cy = corners.map { it.y }.average()
            return corners.sortedBy { atan2(it.y - cy, it.x - cx) }
        }

        private fun rectangle(w: Double, h: Double) = listOf(0.0 to 0.0, w to 0.0, w to h, 0.0 to h)

        /**
         * Which side is the long one cannot be read from the drawn lengths when the photograph is
         * inclined. With the usual field of view of a phone, only the right choice yields a real
         * rectangle: both axes seen with the same scale and perpendicular to each other.
         */
        private fun squareness(image: List<Pair<Double, Double>>, w: Double, h: Double, width: Int, height: Int): Double {
            val m = homography(rectangle(w, h), image) ?: return Double.POSITIVE_INFINITY
            val focal = maxOf(width, height) * .75
            fun axis(c: Int) = doubleArrayOf((m[c] - width / 2.0 * m[6 + c]) / focal,
                (m[3 + c] - height / 2.0 * m[6 + c]) / focal, m[6 + c])
            val a = axis(0)
            val b = axis(1)
            val sizeA = sqrt(a.sumOf { it * it })
            val sizeB = sqrt(b.sumOf { it * it })
            if (sizeA < 1e-15 || sizeB < 1e-15) return Double.POSITIVE_INFINITY
            return abs(ln(sizeA / sizeB))
        }

        /** Maps the four [from] points onto the four [to] points. */
        private fun homography(from: List<Pair<Double, Double>>, to: List<Pair<Double, Double>>): DoubleArray? {
            val m = Array(8) { DoubleArray(9) }
            for (i in 0..3) {
                val (x, y) = from[i]
                val (u, v) = to[i]
                m[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                m[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
            }
            for (column in 0..7) {
                val pivot = (column..7).maxBy { abs(m[it][column]) }
                if (abs(m[pivot][column]) < 1e-12) return null
                val row = m[pivot]; m[pivot] = m[column]; m[column] = row
                for (other in 0..7) if (other != column) {
                    val factor = m[other][column] / row[column]
                    for (k in column..8) m[other][k] -= factor * row[k]
                }
            }
            val result = DoubleArray(9) { if (it == 8) 1.0 else m[it][8] / m[it][it] }
            return result.takeIf { values -> values.all { it.isFinite() } }
        }
    }
}
