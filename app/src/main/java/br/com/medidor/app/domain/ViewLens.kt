package br.com.medidor.app.domain

import kotlin.math.hypot

/** How much the lens of the Pontos mode enlarges the place under the crosshair. */
internal enum class AimZoom(val label: String, val factor: Float) {
    CLOSE("3×", 3f), CLOSER("6×", 6f), OFF("1×", 1f);

    fun next() = entries[(ordinal + 1) % entries.size]
}

/**
 * Round magnifier over the camera view: the place around ([sourceX], [sourceY]) is shown enlarged
 * around ([x], [y]). All the measures are in pixels of the view.
 */
internal data class ViewLens(
    val sourceX: Float, val sourceY: Float, val x: Float, val y: Float, val radius: Float, val zoom: Float
) {
    /** Half of the width of the place that is seen through the lens. */
    val reach get() = radius / zoom

    fun covers(px: Float, py: Float) = hypot(px - x, py - y) <= radius

    companion object {
        private const val SIZE = .17f
        /** Distance from the finger to the lens, relative to the radius. */
        private const val CLEARANCE = .75f
        const val DRAG_ZOOM = 3f

        private fun radius(width: Int, height: Int) = minOf(width, height) * SIZE

        /**
         * On the crosshair itself, so there is no other place to look at. The lines that end on the
         * crosshair cross the lens towards its middle, where they would be without it.
         */
        fun aiming(width: Int, height: Int, zoom: AimZoom): ViewLens? =
            if (zoom == AimZoom.OFF || width <= 0 || height <= 0) null
            else ViewLens(width / 2f, height / 2f, width / 2f, height / 2f, radius(width, height), zoom.factor)

        /** Above the finger that drags a point, or below it near the top, always entirely on the view. */
        fun dragging(touchX: Float, touchY: Float, width: Int, height: Int): ViewLens? {
            if (width <= 0 || height <= 0 || touchX !in 0f..width.toFloat() || touchY !in 0f..height.toFloat()) return null
            val radius = radius(width, height)
            val away = radius * (1 + CLEARANCE)
            val above = touchY - away
            return ViewLens(touchX, touchY, touchX.coerceIn(radius, width - radius),
                (if (above >= radius) above else touchY + away).coerceIn(radius, height - radius), radius, DRAG_ZOOM)
        }
    }
}
