package br.com.medidor.app.domain

/** Finds the corners of the object under a point of a picture, as precise as its pixels allow. */
internal class EdgeCorners(segment: (region: MaskRegion, touch: Pair<Double, Double>) -> ObjectMask) {
    private companion object {
        /** Distance, in pixels of an image of [REFERENCE] pixels, that the mask may be from the edge. */
        const val REACH = 8.0
        const val REFERENCE = 640.0
    }

    private val search = EdgeSearch(segment)

    /** [near]: where the object being followed should be. */
    fun find(picture: EdgePicture, target: Pair<Double, Double>, near: List<Pair<Double, Double>>? = null): List<Pair<Double, Double>>? {
        val outline = search.find(picture.width, picture.height, target, near) ?: return null
        val reach = REACH * maxOf(1.0, maxOf(picture.width, picture.height) / REFERENCE)
        return ContourEdgeRefinement.refine(OutlineCorners.simplified(outline.corners), picture.width, picture.height, reach, picture::luma)
    }
}
