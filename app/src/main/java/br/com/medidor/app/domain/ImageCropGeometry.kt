package br.com.medidor.app.domain

/**
 * Transform image-analysis crop pixels from an upright image to the original
 * YUV buffer. CameraX supplies the crop and clockwise rotation metadata.
 */
data class ImageCropGeometry(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int
) {
    init {
        require(left >= 0 && top >= 0 && width > 0 && height > 0)
        require(rotationDegrees in setOf(0,90,180,270))
    }

    val uprightWidth: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width
    val uprightHeight: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height

    fun rawCoordinates(x: Int, y: Int): Pair<Int,Int> {
        require(x in 0 until uprightWidth && y in 0 until uprightHeight)
        return rawX(x, y) to rawY(x, y)
    }

    /** For reading many pixels: the same as [rawCoordinates], without checking or creating anything. */
    fun rawX(x: Int, y: Int): Int = when (rotationDegrees) {
        90 -> left + y
        180 -> left + width - 1 - x
        270 -> left + width - 1 - y
        else -> left + x
    }

    fun rawY(x: Int, y: Int): Int = when (rotationDegrees) {
        90 -> top + height - 1 - x
        180 -> top + height - 1 - y
        270 -> top + x
        else -> top + y
    }
}

/** PreviewView FILL_CENTER with a shared CameraX ViewPort fills the overlay. */
object LiveViewportMapping {
    fun point(touchX: Float, touchY: Float, viewWidth: Float, viewHeight: Float):
        Pair<Float,Float>? {
        if (!touchX.isFinite() || !touchY.isFinite() ||
            viewWidth <= 0 || viewHeight <= 0 ||
            touchX < 0f || touchX > viewWidth ||
            touchY < 0f || touchY > viewHeight) return null
        return (touchX / viewWidth).coerceIn(0f,1f) to
            (touchY / viewHeight).coerceIn(0f,1f)
    }
}
