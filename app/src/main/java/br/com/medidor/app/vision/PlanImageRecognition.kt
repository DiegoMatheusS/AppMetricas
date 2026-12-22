package br.com.medidor.app.vision

import android.graphics.Bitmap
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.PixelSegment
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanPixel
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanRaster
import br.com.medidor.app.domain.PlanReader
import br.com.medidor.app.domain.PlanRecognitionDraft
import br.com.medidor.app.domain.PlanTilt
import br.com.medidor.app.domain.PlanWall
import br.com.medidor.app.domain.WallSection
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Prepares the image of a plan for [PlanReader]: even lighting, and the places that look like the body of a wall. */
internal object PlanImageRecognition {
    private const val MAX_SIZE = 1600.0
    /** Finer than this, only the grain of the paper is added. */
    private const val MAX_PIXELS_PER_METER = 120.0
    /** Degrees. Turning blurs the lines, so an almost straight photo is read as it is. */
    private const val MIN_TILT = .4
    /** A plan has far fewer. More than this comes from the texture of something else. */
    private const val MAX_STROKES = 1000

    fun detect(bitmap: Bitmap, floor: PlanFloor): PlanRecognitionDraft {
        NativeVision.requireAvailable()
        require(floor.calibrated) { "Calibre uma distância da planta antes de reconhecer as paredes." }
        val scale = checkNotNull(FloorPlanMath.pixelsPerMeter(floor)) * bitmap.width / floor.imageWidth
        val ratio = minOf(1.0, MAX_SIZE / maxOf(bitmap.width, bitmap.height), MAX_PIXELS_PER_METER / scale)
        val small = Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
            (bitmap.height * ratio).roundToInt().coerceAtLeast(1), true)
        try {
            require(small.width >= 32 && small.height >= 32) { "Use uma imagem maior para reconhecer a planta." }
            val pixelsPerMeter = scale * small.width / bitmap.width
            return MatScope().use { scope ->
                val crooked = ink(scope, small, pixelsPerMeter)
                val turn = Turn(PlanTilt.degrees(strokes(raster(crooked).drawn(), pixelsPerMeter)), crooked.cols(), crooked.rows())
                val ink = turn.straighten(scope, crooked)
                val material = material(scope, ink, pixelsPerMeter)
                val draft = PlanReader(raster(ink), raster(material), pixelsPerMeter).read { strokes(it, pixelsPerMeter) }
                draft.copy(walls = draft.walls.map { PlanWall(turn.back(it.start), turn.back(it.end)) })
            }
        } finally { if (small !== bitmap) small.recycle() }
    }

    /** Makes the walls of a crooked photo horizontal and vertical, on a canvas where nothing is cut off. */
    private class Turn(degrees: Double, private val width: Int, private val height: Int) {
        private val angle = Math.toRadians(degrees).takeIf { abs(degrees) >= MIN_TILT } ?: 0.0
        private val newWidth = (abs(cos(angle)) * width + abs(sin(angle)) * height).roundToInt()
        private val newHeight = (abs(sin(angle)) * width + abs(cos(angle)) * height).roundToInt()

        fun straighten(scope: MatScope, image: Mat): Mat {
            if (angle == 0.0) return image
            val matrix = scope.own(Mat(2, 3, CvType.CV_64F))
            matrix.put(0, 0, cos(angle), sin(angle), newWidth / 2.0 - cos(angle) * width / 2 - sin(angle) * height / 2,
                -sin(angle), cos(angle), newHeight / 2.0 + sin(angle) * width / 2 - cos(angle) * height / 2)
            return scope.own(Mat()).also {
                Imgproc.warpAffine(image, it, matrix, Size(newWidth.toDouble(), newHeight.toDouble()), Imgproc.INTER_LINEAR,
                    Core.BORDER_CONSTANT, Scalar(0.0))
            }
        }

        fun back(point: PlanPoint): PlanPoint {
            val x = (point.x - .5) * newWidth
            val y = (point.y - .5) * newHeight
            return PlanPoint(((cos(angle) * x - sin(angle) * y) / width + .5).coerceIn(0.0, 1.0).toFloat(),
                ((sin(angle) * x + cos(angle) * y) / height + .5).coerceIn(0.0, 1.0).toFloat())
        }
    }

    /** How much darker each pixel is than the paper around it, whatever the shadows on the photo. */
    private fun ink(scope: MatScope, bitmap: Bitmap, pixelsPerMeter: Double): Mat {
        val rgba = scope.own(Mat())
        val gray = scope.own(Mat())
        Utils.bitmapToMat(bitmap, rgba)
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        val paper = scope.own(Mat())
        // Wider than any wall, so that only the paper is left.
        Imgproc.morphologyEx(gray, paper, Imgproc.MORPH_CLOSE, square(scope, .6 * pixelsPerMeter))
        Imgproc.blur(paper, paper, odd(.6 * pixelsPerMeter).let { Size(it, it) })
        val light = scope.own(Mat())
        Core.divide(gray, paper, light, 255.0)
        return scope.own(Mat()).also { Core.bitwise_not(light, it) }
    }

    /** Thick strokes, and the narrow closed spaces between the two lines of a wall. */
    private fun material(scope: MatScope, ink: Mat, pixelsPerMeter: Double): Mat {
        val drawn = scope.own(Mat())
        Imgproc.threshold(ink, drawn, WallSection.INK.toDouble(), 255.0, Imgproc.THRESH_BINARY)
        val solid = scope.own(Mat())
        Imgproc.morphologyEx(drawn, solid, Imgproc.MORPH_OPEN, disc(scope, .05 * pixelsPerMeter))
        // Small breaks in a line would connect the inside of the wall to the room.
        val sealed = scope.own(Mat())
        Imgproc.morphologyEx(drawn, sealed, Imgproc.MORPH_CLOSE, square(scope, 3.0))
        val blank = scope.own(Mat())
        Core.bitwise_not(sealed, blank)
        val rooms = scope.own(Mat())
        Imgproc.morphologyEx(blank, rooms, Imgproc.MORPH_OPEN, disc(scope, .34 * pixelsPerMeter))
        val narrow = scope.own(Mat())
        Core.subtract(blank, rooms, narrow)
        val inside = closedSpaces(scope, narrow, rooms, .3 * pixelsPerMeter, .04 * pixelsPerMeter)
        // The lines around those spaces are part of the wall too.
        Imgproc.dilate(inside, inside, square(scope, 9.0))
        val allowed = scope.own(Mat())
        Core.bitwise_or(sealed, narrow, allowed)
        Core.bitwise_and(inside, allowed, inside)
        return scope.own(Mat()).also { Core.bitwise_or(solid, inside, it) }
    }

    /** Leaves out the narrow places that are open to a room, such as the space between a bed and the wall. */
    private fun closedSpaces(scope: MatScope, narrow: Mat, rooms: Mat, minLength: Double, maxOpening: Double): Mat {
        val labels = scope.own(Mat())
        val stats = scope.own(Mat())
        val count = Imgproc.connectedComponentsWithStats(narrow, labels, stats, scope.own(Mat()), 4, CvType.CV_32S)
        val label = IntArray(narrow.rows() * narrow.cols()).also { labels.get(0, 0, it) }
        val room = ByteArray(label.size).also { rooms.get(0, 0, it) }
        val border = IntArray(count)
        val open = IntArray(count)
        val width = narrow.cols()
        for (index in label.indices) {
            val own = label[index]
            if (own == 0) continue
            var edge = false
            var toRoom = false
            for (next in intArrayOf(index - 1, index + 1, index - width, index + width)) {
                if (next !in label.indices || label[next] == own) continue
                edge = true
                if (room[next].toInt() != 0) toRoom = true
            }
            if (edge) border[own]++
            if (toRoom) open[own]++
        }
        val size = IntArray(5)
        val keep = BooleanArray(count) { own ->
            if (own == 0) return@BooleanArray false
            stats.get(own, 0, size)
            val left = size[Imgproc.CC_STAT_LEFT]
            val top = size[Imgproc.CC_STAT_TOP]
            val right = left + size[Imgproc.CC_STAT_WIDTH]
            val bottom = top + size[Imgproc.CC_STAT_HEIGHT]
            // Between the frame of the sheet and the edge of the photo there is no wall.
            val inside = left > 0 && top > 0 && right < width && bottom < narrow.rows()
            inside && maxOf(right - left, bottom - top) >= minLength && open[own] <= minOf(border[own] * .03, maxOpening)
        }
        val result = scope.own(Mat(narrow.size(), CvType.CV_8U))
        result.put(0, 0, ByteArray(label.size) { if (keep[label[it]]) -1 else 0 })
        return result
    }

    /** Straight strokes in any direction. The same wall gives several of them. */
    private fun strokes(raster: PlanRaster, pixelsPerMeter: Double): List<PixelSegment> = MatScope().use { scope ->
        val mask = scope.own(Mat(raster.height, raster.width, CvType.CV_8U))
        mask.put(0, 0, raster.values)
        val lines = scope.own(Mat())
        Imgproc.HoughLinesP(mask, lines, 1.0, Math.PI / 360, 35, .6 * pixelsPerMeter, .08 * pixelsPerMeter)
        (0 until lines.rows()).map { lines.get(it, 0) }.map { PixelSegment(PlanPixel(it[0], it[1]), PlanPixel(it[2], it[3])) }
            .sortedByDescending { it.vector.length }.take(MAX_STROKES)
    }

    private fun raster(mat: Mat) = PlanRaster(mat.cols(), mat.rows(), ByteArray(mat.cols() * mat.rows()).also { mat.get(0, 0, it) })

    private fun odd(size: Double) = (size.roundToInt() / 2 * 2 + 1).coerceAtLeast(3).toDouble()
    private fun square(scope: MatScope, size: Double) =
        scope.own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(odd(size), odd(size))))
    private fun disc(scope: MatScope, size: Double) =
        scope.own(Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(odd(size), odd(size))))
}
