package br.com.medidor.app.domain

/** Canny thresholds adapted to frame brightness range, without an ML model. */
data class EdgeThresholds(val low: Double, val high: Double, val contrast: Int)

object AdaptiveEdgeThresholds {
    fun fromArgb(pixels: IntArray): EdgeThresholds? {
        if (pixels.isEmpty()) return null
        val histogram = IntArray(256)
        for (pixel in pixels) {
            val gray = (299 * ((pixel ushr 16) and 255) +
                587 * ((pixel ushr 8) and 255) +
                114 * (pixel and 255)) / 1000
            histogram[gray]++
        }
        fun quantile(fraction: Double): Int {
            val count = (pixels.size * fraction).toInt()
            var cumulative = 0
            for (i in histogram.indices) {
                cumulative += histogram[i]
                if (cumulative > count) return i
            }
            return 255
        }
        val broad = quantile(.90) - quantile(.10)
        // A small object covers less than a tenth of the frame and is invisible to those limits.
        // The wider ones also see sensor noise, so they must show a clear difference.
        val spread = if (broad >= 10) broad else
            (quantile(.995) - quantile(.005)).takeIf { it >= 30 } ?: return null
        return EdgeThresholds(
            low = (spread * .21).coerceIn(12.0, 70.0),
            high = (spread * .62).coerceIn(32.0, 175.0),
            contrast = spread
        )
    }
}
