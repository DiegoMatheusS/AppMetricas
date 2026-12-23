package br.com.medidor.app.vision

import br.com.medidor.app.domain.PlaneMove
import java.io.Closeable
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.imgproc.Imgproc
import org.opencv.video.Video

/**
 * Follows how the table moves in the small pictures of the camera, by the details of the pieces and
 * of the table itself. Use it from one thread.
 */
internal class CameraMotion : Closeable {
    private companion object {
        const val DETAILS = 150
        const val QUALITY = .01
        const val APART = 7.0
        /** With fewer details that agree about the movement, it is not known. */
        const val LEAST = 6
        const val AGREED = .4
        /** Pixels that a detail may be away from where the others say it is. */
        const val TOLERANCE = 1.5
        /** Between two pictures nothing gets this many times larger or smaller. */
        const val MOST_GROWTH = 1.25
    }

    private var before: Mat? = null

    /** The movement since the picture before this one. Null when it is the first or the camera moved too fast. */
    fun follow(pixels: IntArray, width: Int, height: Int): PlaneMove? {
        NativeVision.requireAvailable()
        val now = Mat(height, width, CvType.CV_8UC1)
        now.put(0, 0, ByteArray(pixels.size) { ((299 * (pixels[it] ushr 16 and 255) + 587 * (pixels[it] ushr 8 and 255) + 114 * (pixels[it] and 255)) / 1000).toByte() })
        val last = before
        before = now
        return try { if (last != null && last.size() == now.size()) movement(last, now) else null } finally { last?.release() }
    }

    private fun movement(last: Mat, now: Mat): PlaneMove? = MatScope().use { scope ->
        val corners = scope.own(MatOfPoint())
        Imgproc.goodFeaturesToTrack(last, corners, DETAILS, QUALITY, APART)
        if (corners.rows() < LEAST) return@use null
        val from = scope.own(MatOfPoint2f(*corners.toArray()))
        val to = scope.own(MatOfPoint2f())
        val found = scope.own(MatOfByte())
        Video.calcOpticalFlowPyrLK(last, now, from, to, found, scope.own(MatOfFloat()))
        val followed = found.toArray()
        val kept = followed.indices.filter { followed[it].toInt() == 1 }
        if (kept.size < LEAST) return@use null
        val starts = from.toArray()
        val ends = to.toArray()
        val agree = scope.own(Mat())
        val move = scope.own(Calib3d.estimateAffinePartial2D(
            scope.own(MatOfPoint2f(*kept.map { starts[it] }.toTypedArray())), scope.own(MatOfPoint2f(*kept.map { ends[it] }.toTypedArray())),
            agree, Calib3d.RANSAC, TOLERANCE))
        if (move.empty() || Core.countNonZero(agree) < maxOf(LEAST.toDouble(), kept.size * AGREED)) return@use null
        val values = DoubleArray(6).also { move.get(0, 0, it) }
        PlaneMove(values[0], values[1], values[2], values[3], values[4], values[5]).takeIf { it.growth in 1 / MOST_GROWTH..MOST_GROWTH }
    }

    override fun close() {
        before?.release()
        before = null
    }
}
