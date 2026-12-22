package br.com.medidor.app.domain

/**
 * Combines the position of one touched point over several camera frames. A single depth reading
 * jumps by some millimeters; the median of consecutive readings does not.
 */
internal class PointSettler(
    first: Point3d, private val startedAt: Long,
    private val required: Int = 7, private val intervalMillis: Long = 70, private val timeoutMillis: Long = 1500
) {
    private val samples = mutableListOf(first)
    private var lastAt = startedAt

    val position: Point3d get() = Point3d(middle { it.x }, middle { it.y }, middle { it.z })

    fun wantsSample(nowMillis: Long) = nowMillis - lastAt >= intervalMillis

    fun add(point: Point3d?, nowMillis: Long) {
        lastAt = nowMillis
        if (point != null && point.x.isFinite() && point.y.isFinite() && point.z.isFinite()) samples += point
    }

    fun finished(nowMillis: Long) = samples.size >= required || nowMillis - startedAt >= timeoutMillis

    private fun middle(axis: (Point3d) -> Double): Double {
        val ordered = samples.map(axis).sorted()
        val half = ordered.size / 2
        return if (ordered.size % 2 == 1) ordered[half] else (ordered[half - 1] + ordered[half]) / 2
    }
}
