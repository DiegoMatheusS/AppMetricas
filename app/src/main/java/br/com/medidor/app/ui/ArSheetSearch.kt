package br.com.medidor.app.ui

import android.media.Image
import br.com.medidor.app.domain.ContourEdgeRefinement
import br.com.medidor.app.domain.ImageRegion
import br.com.medidor.app.vision.VisualBoundaryDetector

/**
 * Looks for outlines with four corners that may be the card beside the object. A card is small, so
 * each call examines one part of the image with twice the detail and the next call another part.
 * The whole image takes a turn too, because a card near the camera is clearer there.
 * Used only from the renderer thread.
 */
internal class ArSheetSearch {
    private companion object {
        /** Left and top of each part, in quarters of the image: the center first, then around it. */
        val PARTS = listOf(1 to 1, 2 to 1, 0 to 1, 1 to 2, 1 to 0, 2 to 2, 0 to 0, 2 to 0, 0 to 2)
    }

    private var turn = 0

    fun reset() { turn = 0 }

    /** Refined corners in pixels of the full image; [near] is where the card was before, if known. */
    fun find(image: Image, near: Pair<Double, Double>?): List<List<Pair<Double, Double>>> {
        val width = image.width / 2
        val height = image.height / 2
        val region = if (near != null) ImageRegion(
            (near.first - width / 2).toInt().coerceIn(0, image.width - width),
            (near.second - height / 2).toInt().coerceIn(0, image.height - height), width, height)
        else PARTS.getOrNull(turn++ % (PARTS.size + 1))?.let { (left, top) ->
            ImageRegion(left * image.width / 4, top * image.height / 4, width, height)
        } ?: ImageRegion(0, 0, image.width, image.height)
        val frame = ArCameraImageSampler.sample(image, region)
        val plane = image.planes[0]
        val brightness = plane.buffer
        val luma = { x: Int, y: Int -> brightness.get(y * plane.rowStride + x * plane.pixelStride).toInt() and 255 }
        return VisualBoundaryDetector.findAll(frame.pixels, frame.width, frame.height).filter { it.corners.size == 4 }.map { found ->
            ContourEdgeRefinement.refine(found.corners.map { region.toImage(it, frame.width, frame.height) }, image.width, image.height,
                ContourEdgeRefinement.searchRadius(region.width, frame.width), luma)
        }
    }
}
