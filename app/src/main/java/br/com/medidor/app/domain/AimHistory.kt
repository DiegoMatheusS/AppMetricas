package br.com.medidor.app.domain

/**
 * Remembers where the crosshair pointed in the last instants. Touching the screen shakes the
 * phone, so the marked position is the one aimed at just before the finger came down. The median
 * of those readings also removes the jitter of a single depth or plane reading.
 */
internal class AimHistory(private val windowMillis: Long = 250, private val keepMillis: Long = 1500) {
    private class Sample(val point: Point3d, val distance: Double, val at: Long)

    private val samples = ArrayDeque<Sample>()

    fun reset() = samples.clear()

    /** [distance] from the camera, in meters: farther points jitter more. */
    fun add(point: Point3d, distance: Double, atMillis: Long) {
        if (!point.x.isFinite() || !point.y.isFinite() || !point.z.isFinite() || !distance.isFinite() || distance <= 0) return
        if (samples.isNotEmpty() && atMillis <= samples.last().at) return
        samples.addLast(Sample(point, distance, atMillis))
        while (samples.first().at < atMillis - keepMillis) samples.removeFirst()
    }

    /** Aimed position at [momentMillis], or null when nothing was aimed at shortly before it. */
    fun at(momentMillis: Long): Point3d? {
        val recent = samples.filter { it.at in momentMillis - windowMillis..momentMillis }
        val last = recent.lastOrNull() ?: return null
        // While the camera is still sweeping, only the readings next to the latest one count.
        val near = recent.filter { MeshGeometry.distance(it.point, last.point) <= maxOf(.01, last.distance * .02) }
        fun middle(axis: (Point3d) -> Double): Double {
            val ordered = near.map { axis(it.point) }.sorted()
            val half = ordered.size / 2
            return if (ordered.size % 2 == 1) ordered[half] else (ordered[half - 1] + ordered[half]) / 2
        }
        return Point3d(middle { it.x }, middle { it.y }, middle { it.z })
    }
}
