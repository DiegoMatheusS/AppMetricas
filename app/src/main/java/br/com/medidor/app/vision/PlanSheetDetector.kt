package br.com.medidor.app.vision

import android.graphics.Bitmap
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanSheetGeometry
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Finds the paper in a photo of a printed plan. A frame drawn on the paper has the same
 * brightness on both sides, so only an outline brighter inside than outside is accepted.
 * Returns null instead of guessing when the sheet does not stand out from the background.
 */
internal object PlanSheetDetector {
    private const val WORK_SIZE = 800.0
    private const val MIN_CONTRAST = 12.0
    private const val INSIDE = .02
    /** Several distances: beyond a thick drawn wall the paper is bright again, beyond the sheet it is not. */
    private val OUTSIDE = listOf(.02, .035, .05, .07)

    fun detect(photo: Bitmap): List<PlanPoint>? {
        NativeVision.requireAvailable()
        val ratio = minOf(1.0, WORK_SIZE / maxOf(photo.width, photo.height))
        val small = Bitmap.createScaledBitmap(photo, (photo.width * ratio).roundToInt().coerceAtLeast(1),
            (photo.height * ratio).roundToInt().coerceAtLeast(1), true)
        try {
            if (small.width < 64 || small.height < 64) return null
            return MatScope().use { scope ->
                val rgba = scope.own(Mat())
                val gray = scope.own(Mat())
                Utils.bitmapToMat(small, rgba)
                Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
                Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
                val width = gray.cols()
                val height = gray.rows()
                val luma = ByteArray(width * height)
                gray.get(0, 0, luma)
                candidates(scope, gray).mapNotNull { mask -> largestSheet(scope, mask, luma, width, height) }
                    .maxByOrNull { it.second }?.first?.let { corners ->
                        PlanSheetGeometry.order(corners.map {
                            PlanPoint((it.x / width).coerceIn(0.0, 1.0).toFloat(),
                                (it.y / height).coerceIn(0.0, 1.0).toFloat())
                        }, width, height)
                    }
            }
        } finally { if (small !== photo) small.recycle() }
    }

    /** Bright regions find paper on a dark table; edges find it when the lighting is uneven. */
    private fun candidates(scope: MatScope, gray: Mat): List<Mat> {
        val bright = scope.own(Mat())
        Imgproc.threshold(gray, bright, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
        val wide = scope.own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0)))
        Imgproc.morphologyEx(bright, bright, Imgproc.MORPH_CLOSE, wide)
        val thin = scope.own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
        return listOf(bright) + listOf(50.0 to 150.0, 20.0 to 60.0).map { (low, high) ->
            scope.own(Mat()).also { edges ->
                Imgproc.Canny(gray, edges, low, high)
                Imgproc.dilate(edges, edges, thin)
            }
        }
    }

    private fun largestSheet(scope: MatScope, mask: Mat, luma: ByteArray, width: Int, height: Int): Pair<List<Point>, Double>? {
        val contours = mutableListOf<MatOfPoint>()
        Imgproc.findContours(mask, contours, scope.own(Mat()), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        contours.forEach { scope.own(it) }
        val frame = width.toDouble() * height
        return contours.map { it to Imgproc.contourArea(it) }.filter { it.second > frame * .12 }
            .sortedByDescending { it.second }.take(20)
            .firstNotNullOfOrNull { (contour, _) ->
                val points = contour.toArray()
                val hull = scope.own(MatOfInt())
                Imgproc.convexHull(contour, hull)
                val outline = scope.own(MatOfPoint2f(*hull.toArray().map { points[it] }.toTypedArray()))
                val quad = scope.own(MatOfPoint2f())
                Imgproc.approxPolyDP(outline, quad, Imgproc.arcLength(outline, true) * .025, true)
                val corners = quad.toArray().toList()
                val area = if (corners.size == 4) Imgproc.contourArea(quad) else 0.0
                if (area in frame * .15..frame * .97 && fullyVisible(corners, width, height) &&
                    brighterInside(corners, luma, width, height)) corners to area
                else null
            }
    }

    /** A corner on the photo border means that the sheet was cut off, which would falsify its scale. */
    private fun fullyVisible(corners: List<Point>, width: Int, height: Int): Boolean {
        val margin = minOf(width, height) * .01
        return corners.all { it.x in margin..width - 1 - margin && it.y in margin..height - 1 - margin }
    }

    private fun brighterInside(corners: List<Point>, luma: ByteArray, width: Int, height: Int): Boolean {
        val centerX = corners.sumOf { it.x } / 4
        val centerY = corners.sumOf { it.y } / 4
        val unit = minOf(width, height)
        fun value(x: Double, y: Double): Int? {
            val column = x.roundToInt()
            val row = y.roundToInt()
            return if (column in 0 until width && row in 0 until height)
                luma[row * width + column].toInt() and 255 else null
        }
        val clear = corners.indices.count { index ->
            val a = corners[index]
            val b = corners[(index + 1) % 4]
            val length = hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1.0)
            var normalX = (b.y - a.y) / length
            var normalY = -(b.x - a.x) / length
            if ((centerX - a.x) * normalX + (centerY - a.y) * normalY < 0) { normalX = -normalX; normalY = -normalY }
            val differences = (1..19).mapNotNull { part ->
                val x = a.x + (b.x - a.x) * part / 20
                val y = a.y + (b.y - a.y) * part / 20
                val inside = value(x + normalX * unit * INSIDE, y + normalY * unit * INSIDE)
                val outside = OUTSIDE.mapNotNull { value(x - normalX * unit * it, y - normalY * unit * it) }
                    .maxOrNull()
                if (inside == null || outside == null) null else inside - outside
            }.sorted()
            differences.size >= 5 && differences[differences.size / 2] >= MIN_CONTRAST
        }
        return clear >= 3
    }
}
