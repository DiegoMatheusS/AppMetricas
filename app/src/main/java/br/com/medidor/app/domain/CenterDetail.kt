package br.com.medidor.app.domain

/** Rectangle of the full camera image that is reduced and analyzed. */
internal data class ImageRegion(val left: Int, val top: Int, val width: Int, val height: Int) {
    /** Center of a pixel of the reduced frame, in continuous coordinates of the full image. */
    fun toImage(p: ContourPixel, reducedWidth: Int, reducedHeight: Int): Pair<Double, Double> =
        left + (p.x + .5) * width / reducedWidth to top + (p.y + .5) * height / reducedHeight
}

/**
 * The contour search runs on a frame of 192 pixels, where a small object has too few of them.
 * Such an object is searched again in the center of the image, where the person points,
 * with twice the detail.
 */
internal object CenterDetail {
    private const val SMALL = .3
    private const val MARGIN = .28

    fun region(width: Int, height: Int) = ImageRegion(width / 4, height / 4, width / 2, height / 2)

    /** True when nothing was [found] in the whole frame or it is small and entirely in the center. */
    fun worthwhile(found: PlanarContourResult?): Boolean = found == null ||
        found.widthFraction <= SMALL && found.heightFraction <= SMALL &&
        found.minX >= found.width * MARGIN && found.maxX <= found.width * (1 - MARGIN) &&
        found.minY >= found.height * MARGIN && found.maxY <= found.height * (1 - MARGIN)
}
