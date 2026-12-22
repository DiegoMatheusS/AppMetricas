package br.com.medidor.app.domain

/** Finds the outline of the object under a point of a picture, as precise as its pixels allow. */
internal class EdgeCorners(segment: (region: MaskRegion, touch: Pair<Double, Double>) -> ObjectMask) {
    private companion object {
        /** How far the mask may be from the edge, relative to the size of the object and in pixels. */
        const val REACH = .02
        const val LEAST = 8.0
        const val MOST = 28.0
        /** Straight sides that cover the mask this well describe the object better than the mask itself. */
        const val STRAIGHT = .98
    }

    private val search = EdgeSearch(segment)

    /** [near]: where the object being followed should be. */
    fun find(picture: EdgePicture, target: Pair<Double, Double>, near: List<Pair<Double, Double>>? = null): MaskOutline.Outline? {
        val found = search.find(picture.width, picture.height, target, near) ?: return null
        val size = maxOf(found.corners.maxOf { it.first } - found.corners.minOf { it.first },
            found.corners.maxOf { it.second } - found.corners.minOf { it.second })
        val corners = ContourEdgeRefinement.refine(OutlineCorners.simplified(found.corners), picture.width, picture.height,
            (size * REACH).coerceIn(LEAST, MOST), picture::luma)
        val straight = AutomaticContourGeometry.agreement(corners, found.trace) >= STRAIGHT
        return MaskOutline.Outline(corners, if (straight) corners else found.trace)
    }
}
