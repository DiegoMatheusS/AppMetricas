package br.com.medidor.app.vision

import android.graphics.Bitmap
import br.com.medidor.app.domain.DoorArc
import br.com.medidor.app.domain.LooseEnds
import br.com.medidor.app.domain.MaskPlanReader
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.PaintedWalls
import br.com.medidor.app.domain.PixelSegment
import br.com.medidor.app.domain.PlanMasks
import br.com.medidor.app.domain.PlanPhoto
import br.com.medidor.app.domain.PlanPixel
import br.com.medidor.app.domain.PlanRaster
import br.com.medidor.app.domain.PlanReading
import br.com.medidor.app.domain.PlanSize
import br.com.medidor.app.domain.PlanText
import br.com.medidor.app.domain.PlanTilt
import br.com.medidor.app.domain.StairFinder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvException
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Reads a photo of a plan in two looks: the first one, over the whole photo, tells where the building is, how big it
 * is drawn and how crooked; the second one sees only the building, straight and in the size that the network knows best.
 */
internal class PlanImageRecognition(private val sight: PlanSight, private val texts: (Mat) -> List<PlanText> = { emptyList() }) {
    private companion object {
        /** Pixels per meter of the second look. */
        const val BEST_DETAIL = 50.0
        /** Blank paper around the building, as a share of its size. */
        const val MARGIN = .08
        /** Degrees. An almost straight photo is read as it is. */
        const val MIN_TILT = .4
        /** Side of the small copy where the shadows of a photo are measured. */
        const val LIGHT_SIZE = 480.0
        const val MAX_STROKES = 1000
        /** Pixels: how wide a wall should be to be looked at closely, and the longest side of the copy made for that. */
        const val CLEAR_WALL = 10.0
        const val LARGEST = 2000.0
        /** Longest side of the picture where the stairs are looked for. */
        const val STAIR_SIZE = 1600.0
        const val COLOR_SIZE = 200.0
        const val MIN_SATURATION = 80.0
        const val COLOR_SHARE = .08
    }

    fun read(bitmap: Bitmap): PlanPhoto {
        NativeVision.requireAvailable()
        return MatScope().use { scope ->
            val rgba = scope.own(Mat())
            Utils.bitmapToMat(bitmap, rgba)
            val photo = evenLight(scope, rgba)
            val found = plan(photo)
            val plan = found?.reading
            // Without them only the scale is less certain, so nothing is lost when they cannot be read.
            val written = if (plan == null) emptyList() else try { texts(photo) } catch (_: CvException) { emptyList() }
            PlanPhoto(plan, bitmap.width, bitmap.height, isColoured(scope, rgba), written, found?.stair)
        }
    }

    /** Everything in pixels of the photo. [stair]: two opposite corners of it. */
    private class Found(val reading: PlanReading, val stair: PixelSegment?)

    /** Null when there is no building in [photo]. */
    private fun plan(photo: Mat): Found? {
        return MatScope().use { scope ->
            val whole = Look(PlanPixel(photo.cols() / 2.0, photo.rows() / 2.0), 0.0, sight.size / maxOf(photo.cols(), photo.rows()).toDouble())
            val first = sight.look(whole.take(scope, photo))
            val rough = MaskPlanReader(first).read { strokes(it) } ?: return@use null
            val look = closer(whole, rough, first)
            val picture = look.take(scope, photo)
            val reading = MaskPlanReader(sight.look(picture)).read { strokes(it) } ?: return@use null
            withArcs(reading, PlanRaster(sight.size, sight.size, picture.inverted()))
                .let { found -> PlanReading(found.walls.map { PixelSegment(look.back(it.start), look.back(it.end)) },
                    found.openings.map { it.copy(start = it.start / look.ratio, end = it.end / look.ratio, leaf = it.leaf?.div(look.ratio)) }, found.thickness / look.ratio) }
                .let { found -> painted(scope, photo, found) ?: LooseEnds.cut(found) }
                .let { found -> Found(found, stair(scope, photo, look, PlanSize.pixelsPerMeter(found))) }
        }
    }

    /** Treads are too close together for the size that the network sees, so they are looked for in a bigger picture. */
    private fun stair(scope: MatScope, photo: Mat, look: Look, pixelsPerMeter: Double): PixelSegment? {
        val side = look.size / look.ratio
        val ratio = minOf(BEST_DETAIL / pixelsPerMeter, STAIR_SIZE / side)
        val near = Look(look.center, look.degrees, ratio, (side * ratio).roundToInt().coerceAtLeast(1))
        return StairFinder(PlanRaster(near.size, near.size, near.take(scope, photo).inverted()), pixelsPerMeter * ratio).find()
            ?.let { PixelSegment(near.back(it.start), near.back(it.end)) }
    }

    /** In a small photo a wall is only two or three pixels wide, too few to tell its paint from a thin line. */
    private fun painted(scope: MatScope, photo: Mat, found: PlanReading): PlanReading? {
        val zoom = (CLEAR_WALL / found.thickness).coerceAtMost(LARGEST / maxOf(photo.cols(), photo.rows())).coerceAtLeast(1.0)
        if (zoom == 1.0) return PaintedWalls(ink(photo), found.thickness).correct(found)
        val large = scope.own(Mat())
        Imgproc.resize(photo, large, Size(), zoom, zoom, Imgproc.INTER_CUBIC)
        return PaintedWalls(ink(large), found.thickness * zoom, zoom).correct(found.times(zoom))?.times(1 / zoom)
    }

    private fun PlanReading.times(ratio: Double) = PlanReading(walls.map { PixelSegment(it.start * ratio, it.end * ratio) },
        openings.map { it.copy(start = it.start * ratio, end = it.end * ratio, leaf = it.leaf?.times(ratio)) }, thickness * ratio)

    private fun ink(photo: Mat) = PlanRaster(photo.cols(), photo.rows(),
        ByteArray(photo.cols() * photo.rows()).also { photo.get(0, 0, it) }.inverted())

    private fun ByteArray.inverted() = ByteArray(size) { (255 - (this[it].toInt() and 255)).toByte() }

    /** "Half moon" always means a door, whatever the network thought of it. */
    private fun withArcs(reading: PlanReading, ink: PlanRaster): PlanReading {
        val arcs = DoorArc(ink)
        return PlanReading(reading.walls, reading.openings.map { opening ->
            val wall = reading.walls[opening.wall]
            val direction = wall.vector.unit() ?: return@map opening
            val arc = arcs.find(wall.start + direction * opening.start, wall.start + direction * opening.end, reading.thickness)
            if (arc == null) opening else opening.copy(type = OpeningType.DOOR, swing = arc.swing, leaf = arc.leaf)
        }, reading.thickness)
    }

    private fun closer(whole: Look, rough: PlanReading, masks: PlanMasks): Look {
        val tilt = PlanTilt.degrees(strokes(masks.walls.on())).takeIf { abs(it) >= MIN_TILT } ?: 0.0
        val turned = Look(whole.center, tilt, whole.ratio)
        // In the direction of the walls, so that the building fills the picture.
        val ends = rough.walls.flatMap { listOf(it.start, it.end) }.map { turned.place(whole.back(it)) }
        val left = ends.minOf { it.x }; val right = ends.maxOf { it.x }
        val top = ends.minOf { it.y }; val bottom = ends.maxOf { it.y }
        val side = maxOf(right - left, bottom - top) * (1 + 2 * MARGIN) + rough.thickness * 4
        val detail = BEST_DETAIL / PlanSize.pixelsPerMeter(rough)
        return Look(turned.back(PlanPixel((left + right) / 2, (top + bottom) / 2)), tilt, whole.ratio * minOf(detail, sight.size / side))
    }

    /** A square of the photo around [center], turned by [degrees], resized by [ratio] and with [size] pixels a side. */
    private inner class Look(val center: PlanPixel, val degrees: Double, val ratio: Double, val size: Int = sight.size) {
        private val angle = Math.toRadians(degrees)
        private val across = PlanPixel(cos(angle), sin(angle))

        fun place(point: PlanPixel): PlanPixel {
            val from = (point - center) * ratio
            return PlanPixel(from.dot(across) + size / 2.0, across.cross(from) + size / 2.0)
        }

        fun back(point: PlanPixel): PlanPixel {
            val x = point.x - size / 2.0
            val y = point.y - size / 2.0
            return center + (across * x + across.normal() * y) * (1 / ratio)
        }

        fun take(scope: MatScope, photo: Mat): ByteArray {
            // Lines much thinner than a pixel of the result would be skipped if the photo was not made smaller first.
            val small = scope.own(Mat())
            Imgproc.resize(photo, small, Size((photo.cols() * ratio).coerceAtLeast(1.0), (photo.rows() * ratio).coerceAtLeast(1.0)), 0.0, 0.0,
                if (ratio < 1) Imgproc.INTER_AREA else Imgproc.INTER_CUBIC)
            val x = center.x * small.cols() / photo.cols()
            val y = center.y * small.rows() / photo.rows()
            val matrix = scope.own(Mat(2, 3, CvType.CV_64F))
            matrix.put(0, 0, across.x, across.y, size / 2.0 - across.x * x - across.y * y,
                -across.y, across.x, size / 2.0 + across.y * x - across.x * y)
            val result = scope.own(Mat())
            Imgproc.warpAffine(small, result, matrix, Size(size.toDouble(), size.toDouble()), Imgproc.INTER_LINEAR,
                Core.BORDER_CONSTANT, Scalar(255.0))
            return ByteArray(size * size).also { result.get(0, 0, it) }
        }
    }

    /** The same white for the whole paper, whatever the shadows on the photo. */
    private fun evenLight(scope: MatScope, rgba: Mat): Mat {
        val gray = scope.own(Mat())
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        val ratio = minOf(1.0, LIGHT_SIZE / maxOf(gray.cols(), gray.rows()))
        val paper = scope.own(Mat())
        Imgproc.resize(gray, paper, Size((gray.cols() * ratio).coerceAtLeast(1.0), (gray.rows() * ratio).coerceAtLeast(1.0)), 0.0, 0.0, Imgproc.INTER_AREA)
        // Wider than any wall, so that only the paper is left.
        val reach = ((LIGHT_SIZE / 12).roundToInt() / 2 * 2 + 1).toDouble().let { Size(it, it) }
        Imgproc.morphologyEx(paper, paper, Imgproc.MORPH_CLOSE, scope.own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT, reach)))
        Imgproc.blur(paper, paper, reach)
        Imgproc.resize(paper, paper, gray.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        return scope.own(Mat()).also { Core.divide(gray, paper, it, 255.0) }
    }

    /** A lamp makes the whole paper a little yellow, which is still black and white. */
    private fun isColoured(scope: MatScope, rgba: Mat): Boolean {
        val small = scope.own(Mat())
        Imgproc.resize(rgba, small, Size(COLOR_SIZE, COLOR_SIZE), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.cvtColor(small, small, Imgproc.COLOR_RGBA2RGB)
        Imgproc.cvtColor(small, small, Imgproc.COLOR_RGB2HSV)
        val vivid = scope.own(Mat())
        Core.inRange(small, Scalar(0.0, MIN_SATURATION, 70.0), Scalar(180.0, 255.0, 255.0), vivid)
        return Core.countNonZero(vivid) > COLOR_SIZE * COLOR_SIZE * COLOR_SHARE
    }

    /** Straight strokes in any direction. The same wall gives several of them. */
    private fun strokes(raster: PlanRaster): List<PixelSegment> = MatScope().use { scope ->
        val mask = scope.own(Mat(raster.height, raster.width, CvType.CV_8U))
        mask.put(0, 0, raster.values)
        val lines = scope.own(Mat())
        Imgproc.HoughLinesP(mask, lines, 1.0, Math.PI / 360, 25, 24.0, 4.0)
        (0 until lines.rows()).map { lines.get(it, 0) }.map { PixelSegment(PlanPixel(it[0], it[1]), PlanPixel(it[2], it[3])) }
            .sortedByDescending { it.vector.length }.take(MAX_STROKES)
    }
}
