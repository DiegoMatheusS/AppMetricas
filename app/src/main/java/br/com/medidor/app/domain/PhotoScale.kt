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
internal sealed class PhotoScale(protected val width: Int, protected val height: Int) {
    /** Position in millimeters, or null beyond the horizon of the reference plane. */
    protected abstract fun millimeters(x: Double, y: Double): Pair<Double, Double>?

    private fun at(p: NormalizedPoint) = millimeters(p.x.toDouble() * width, p.y.toDouble() * height)

    fun distance(a: NormalizedPoint, b: NormalizedPoint): Double? {
        val from = at(a) ?: return null
        val to = at(b) ?: return null
        return hypot(from.first - to.first, from.second - to.second).takeIf { it.isFinite() }
    }

    /** Sum of the stretches between consecutive points, in millimeters. */
    fun path(points: List<NormalizedPoint>): Double? {
        if (points.size < 2) return null
        return points.zipWithNext { a, b -> distance(a, b) ?: return null }.sum()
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

    private class Linear(width: Int, height: Int, private val ratio: Double) : PhotoScale(width, height) {
        override fun millimeters(x: Double, y: Double) = x * ratio to y * ratio
    }

    private class Planar(width: Int, height: Int, private val h: DoubleArray, private val sign: Double) :
        PhotoScale(width, height) {
        override fun millimeters(x: Double, y: Double): Pair<Double, Double>? {
            val w = (h[6] * x + h[7] * y + h[8]) * sign
            if (w < 1e-3) return null
            return (h[0] * x + h[1] * y + h[2]) * sign / w to (h[3] * x + h[4] * y + h[5]) * sign / w
        }
    }

    companion object {
        /** Main camera of a phone: distance to the lens relative to the long side of the photograph. */
        private const val USUAL_FOCAL = .75

        /** One known length: correct only when the photograph was taken straight from the front. */
        fun line(a: NormalizedPoint, b: NormalizedPoint, millimeters: Double, width: Int, height: Int): PhotoScale? {
            val pixels = PhotoCalibration.distancePixels(a, b, width, height)
            if (!ReferenceMarkQuality.isReadable(pixels) || !millimeters.isFinite() || millimeters <= 0) return null
            return Linear(width, height, millimeters / pixels)
        }

        /**
         * Four corners of a known rectangle, in any order: also corrects an inclined photograph.
         * [turned] exchanges the long and the short side when they were recognized the wrong way.
         */
        fun sheet(
            corners: List<NormalizedPoint>, sheet: ReferenceSheet, width: Int, height: Int, turned: Boolean = false
        ): PhotoScale? {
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
            val likely = candidates.minBy { (w, h) -> squareness(image, w, h, width, height) }
            val (w, h) = if (turned) candidates.first { it != likely } else likely
            val target = rectangle(w, h)
            val matrix = homography(image, target) ?: return null
            val sign = if (matrix[6] * image[0].first + matrix[7] * image[0].second + matrix[8] >= 0) 1.0 else -1.0
            return Planar(width, height, matrix, sign)
        }

        /**
         * How much [measure] changes when each corner of the sheet and each point of [marks] is
         * about [pixels] away from the real edge. It covers the marking, not a sheet in another plane.
         */
        fun sheetMargin(
            corners: List<NormalizedPoint>, sheet: ReferenceSheet, width: Int, height: Int, turned: Boolean,
            marks: List<NormalizedPoint>, pixels: Double = 1.5, measure: (PhotoScale, List<NormalizedPoint>) -> Double?
        ): Double? {
            val scale = sheet(corners, sheet, width, height, turned) ?: return null
            val value = measure(scale, marks) ?: return null
            // Towards the middle of the photograph, because a mark may lie right on its border.
            fun inwards(position: Float, size: Int) = position + (if (position > .5f) -pixels else pixels).toFloat() / size
            fun moved(points: List<NormalizedPoint>, index: Int, horizontal: Boolean) = points.mapIndexed { i, p ->
                if (i != index) p else if (horizontal) p.copy(x = inwards(p.x, width)) else p.copy(y = inwards(p.y, height))
            }
            var squares = 0.0
            for (horizontal in listOf(true, false)) {
                for (index in corners.indices) {
                    val other = sheet(moved(corners, index, horizontal), sheet, width, height, turned) ?: return null
                    val change = (measure(other, marks) ?: return null) - value
                    squares += change * change
                }
                for (index in marks.indices) {
                    val change = (measure(scale, moved(marks, index, horizontal)) ?: return null) - value
                    squares += change * change
                }
            }
            return sqrt(squares).takeIf { it.isFinite() }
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
         * inclined. Seen through the usual lens of a phone, only the right choice has the same
         * scale along both sides. A steep photograph with a strong zoom may still be ambiguous.
         */
        private fun squareness(image: List<Pair<Double, Double>>, w: Double, h: Double, width: Int, height: Int): Double {
            val m = homography(rectangle(w, h), image) ?: return Double.POSITIVE_INFINITY
            fun axis(c: Int) = doubleArrayOf(m[c] - width / 2.0 * m[6 + c], m[3 + c] - height / 2.0 * m[6 + c], m[6 + c])
            val a = axis(0)
            val b = axis(1)
            val focal = maxOf(width, height) * USUAL_FOCAL
            fun size(axis: DoubleArray) = sqrt((axis[0] * axis[0] + axis[1] * axis[1]) / (focal * focal) + axis[2] * axis[2])
            val sizeA = size(a)
            val sizeB = size(b)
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
