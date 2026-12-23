package br.com.medidor.app.domain

/** What a closer look says about a piece found by contrast. */
internal sealed interface PieceLook {
    /** There is an object there, with the same outline. */
    data object Confirmed : PieceLook
    /** It is only a part of an object, which has this [outline]. */
    class PartOf(val outline: ConvexShape) : PieceLook
    data object Unsure : PieceLook
}

/**
 * Looks at one piece at a time with the segmentation model that also finds the object under a
 * touch when measuring. The contrast finds every piece at once, but it can mistake a drawing on a
 * coin for a piece, or dirt for one; the model knows what a whole object looks like.
 */
internal class PieceInspector(private val segment: (region: MaskRegion, touch: Pair<Double, Double>) -> ObjectMask) {
    private companion object {
        /** Side of the part of the picture to look at, relative to the piece. */
        const val ZOOM = 1.8
        /** When the object does not fit in the first look, it may be much larger than the piece. */
        const val WIDER_ZOOM = 4.0
        const val SAME = .75
        /** The model answers for any place. A whole object gives the same outline from another point of it. */
        const val SAME_AGAIN = .9
        const val INSIDE = .85
        /** Both outlines go along the same edge, so what is compared is a little inside it. */
        const val WITHIN = .9
    }

    fun look(width: Int, height: Int, piece: Piece): PieceLook {
        val own = piece.outline.map { it.x to it.y }
        val seen = outline(width, height, piece.outline, piece.center, ZOOM)
            ?: outline(width, height, piece.outline, piece.center, WIDER_ZOOM) ?: return PieceLook.Unsure
        if (AutomaticContourGeometry.agreement(own, seen) >= SAME) return PieceLook.Confirmed
        val within = piece.outline.map { piece.center + (it - piece.center) * WITHIN }
        if (within.count { AutomaticContourGeometry.contains(seen, it.x to it.y) } < within.size * INSIDE) return PieceLook.Unsure
        val whole = seen.map { PlanPixel(it.first, it.second) }.convexHull()
        val again = outline(width, height, whole, whole.center(), ZOOM) ?: return PieceLook.Unsure
        return if (AutomaticContourGeometry.agreement(seen, again) >= SAME_AGAIN) PieceLook.PartOf(whole) else PieceLook.Unsure
    }

    private fun outline(width: Int, height: Int, around: ConvexShape, touch: PlanPixel, zoom: Double): List<Pair<Double, Double>>? {
        val left = around.minOf { it.x }
        val top = around.minOf { it.y }
        val right = around.maxOf { it.x }
        val bottom = around.maxOf { it.y }
        val side = maxOf(right - left, bottom - top) * zoom
        val region = MaskRegion((left + right - side) / 2, (top + bottom - side) / 2, side, side)
        val at = touch.x to touch.y
        return MaskOutline.find(segment(region, at), width, height, at)?.trace
    }
}
