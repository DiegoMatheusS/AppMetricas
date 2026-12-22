package br.com.medidor.app.domain

/** Tells when a measured object is no longer in front of the camera, so another one may be measured. */
internal class OutlineVisibility(private val patienceMillis: Long = 1500) {
    private var goneSince: Long? = null

    fun reset() { goneSince = null }

    /**
     * [corners] are in the view; null is behind the camera. True once no part of the object was seen
     * for a while, because a quick shake of the hand must not discard a measurement.
     */
    fun left(corners: List<Pair<Float, Float>?>, width: Int, height: Int, nowMillis: Long): Boolean {
        if (corners.isEmpty() || inView(corners, width, height)) {
            goneSince = null
            return false
        }
        val since = goneSince ?: nowMillis.also { goneSince = it }
        return nowMillis - since >= patienceMillis
    }

    /** A large object seen from close may have every corner outside, but not its sides or its middle. */
    private fun inView(corners: List<Pair<Float, Float>?>, width: Int, height: Int): Boolean {
        fun seen(x: Float, y: Float) = x >= 0 && y >= 0 && x <= width && y <= height
        val points = corners.filterNotNull()
        if (points.any { seen(it.first, it.second) }) return true
        if (points.size < corners.size) return false
        val middle = points.map { it.first }.average().toFloat() to points.map { it.second }.average().toFloat()
        return seen(middle.first, middle.second) || points.indices.any {
            val next = points[(it + 1) % points.size]
            (1..7).any { step -> seen(points[it].first + (next.first - points[it].first) * step / 8,
                points[it].second + (next.second - points[it].second) * step / 8) }
        }
    }
}
