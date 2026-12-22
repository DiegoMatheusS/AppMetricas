package br.com.medidor.app.ui

import android.media.Image
import br.com.medidor.app.domain.CenterDetail
import br.com.medidor.app.domain.ContourEdgeRefinement
import br.com.medidor.app.domain.ContourPixel
import br.com.medidor.app.domain.ImageRegion
import br.com.medidor.app.domain.LiveContourTracking
import br.com.medidor.app.domain.NormalizedPoint
import br.com.medidor.app.domain.ObjectOutline
import br.com.medidor.app.domain.ObjectSelectionGeometry
import br.com.medidor.app.domain.PlanarContourResult
import br.com.medidor.app.vision.VisualBoundary
import br.com.medidor.app.vision.VisualBoundaryDetector

/** Contour in pixels of the full camera image; [searchRadius] is how far its real edge may be. */
internal class CameraContour(
    val corners: List<Pair<Double, Double>>, val trace: List<Pair<Double, Double>>, val searchRadius: Double
)

/** Finds the object to measure in the camera image. Used only from the renderer thread. */
internal class ArContourSearch {
    private companion object { const val MAX_MISSES = 5 }

    private var previous: PlanarContourResult? = null
    private var previousDetail: PlanarContourResult? = null
    private var chosen: PlanarContourResult? = null
    private var misses = 0

    fun reset() {
        previous = null
        previousDetail = null
        chosen = null
        misses = 0
    }

    /**
     * The main object in front of the camera, with more detail when it is small. The [reference]
     * beside it, in pixels of the full image, only gives the size.
     */
    fun main(image: Image, reference: List<Pair<Double, Double>>? = null): CameraContour? {
        val whole = ImageRegion(0, 0, image.width, image.height)
        val frame = ArCameraImageSampler.sample(image, whole)
        val found = VisualBoundaryDetector.find(frame.pixels, frame.width, frame.height, previous,
            reference?.let { place(it, whole, frame) })
        if (found != null) previous = found.region
        if (CenterDetail.worthwhile(found?.region)) {
            val center = CenterDetail.region(image.width, image.height)
            val detail = ArCameraImageSampler.sample(image, center)
            val near = VisualBoundaryDetector.find(detail.pixels, detail.width, detail.height, previousDetail,
                reference?.let { place(it, center, detail) })
            if (near != null) {
                previousDetail = near.region
                return contour(near, center, detail)
            }
        }
        return found?.let { contour(it, whole, frame) }
    }

    /** The object under [target], and then the same one while the camera moves; [radius] is the reach of the touch relative to the longest side of the image. */
    fun at(image: Image, target: NormalizedPoint, radius: Float, areaMode: Boolean): CameraContour? {
        if (target.x !in 0f..1f || target.y !in 0f..1f) return null
        val whole = ImageRegion(0, 0, image.width, image.height)
        val frame = ArCameraImageSampler.sample(image, whole)
        fun normalized(p: ContourPixel) = NormalizedPoint(
            ((p.x + .5f) / frame.width).coerceIn(0f, 1f), ((p.y + .5f) / frame.height).coerceIn(0f, 1f))
        val boundaries = VisualBoundaryDetector.findAll(frame.pixels, frame.width, frame.height).filter { it.corners.size >= 3 }
        val before = chosen
        val found = if (before != null) {
            // A drawing inside the object must not take its place when the edges are missed for a moment.
            boundaries.filter { LiveContourTracking.sameObject(before, it.region) }
                .maxByOrNull { LiveContourTracking.overlap(before, it.region) }
        } else {
            val outlines = boundaries.map { ObjectOutline(it.corners.map(::normalized), it.trace.map(::normalized)) }
            ObjectSelectionGeometry.hits(outlines, target, frame.width, frame.height,
                (radius * maxOf(frame.width, frame.height)).toDouble(), areaMode).firstOrNull()?.let { boundaries[outlines.indexOf(it)] }
        }
        if (found == null) {
            if (++misses >= MAX_MISSES) chosen = null
            return null
        }
        misses = 0
        chosen = found.region
        return contour(found, whole, frame)
    }

    private fun place(corners: List<Pair<Double, Double>>, region: ImageRegion, frame: LiveRgbFrame): PlanarContourResult {
        val reduced = corners.map { (x, y) -> ContourPixel(((x - region.left) * frame.width / region.width).toInt(),
            ((y - region.top) * frame.height / region.height).toInt()) }
        val left = reduced.minOf { it.x }
        val top = reduced.minOf { it.y }
        val right = reduced.maxOf { it.x }
        val bottom = reduced.maxOf { it.y }
        return PlanarContourResult(frame.width, frame.height, left, top, right, bottom, (right - left + 1) * (bottom - top + 1), reduced)
    }

    private fun contour(found: VisualBoundary, region: ImageRegion, frame: LiveRgbFrame): CameraContour {
        fun full(points: List<ContourPixel>) = points.map { region.toImage(it, frame.width, frame.height) }
        return CameraContour(full(found.corners), full(found.trace),
            ContourEdgeRefinement.searchRadius(region.width, frame.width))
    }
}
