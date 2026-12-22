package br.com.medidor.app.ui

import android.graphics.PointF
import android.media.Image
import br.com.medidor.app.domain.OutlineZones
import br.com.medidor.app.domain.Point3d
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.exceptions.NotYetAvailableException
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Points of the scene whose distance ARCore itself trusts. The filled depth image used by hit tests
 * has a value everywhere, including guesses on plain surfaces; the raw one says how sure it is, and
 * the tracked features come from the same measurements that place the camera.
 */
internal class ArReliablePoints(
    private val frame: Frame, private val eye: Point3d, private val forward: Point3d,
    private val direction: (PointF) -> Point3d?
) {
    private companion object {
        /** Of 255. */
        const val DEPTH_CONFIDENCE = 128
        const val FEATURE_CONFIDENCE = .3f
        const val NEAREST = .12
        const val FARTHEST = 8.0
        const val GRID = 14
        const val MOST = 24
    }

    /**
     * Points [first] on the object and [second] on its edges and just outside them. The outline may
     * come from an earlier image: [project] tells where a point was in it.
     */
    fun near(outline: List<PointF>, project: (Point3d) -> PointF?): Pair<List<Point3d>, List<Point3d>> {
        val zones = OutlineZones(outline.map { it.x.toDouble() to it.y.toDouble() })
        val inside = mutableListOf<Point3d>()
        val around = mutableListOf<Point3d>()
        fun keep(point: Point3d, edges: Boolean) {
            val at = project(point) ?: return
            when (zones.of(at.x.toDouble(), at.y.toDouble())) {
                OutlineZones.Zone.INSIDE -> inside += point
                OutlineZones.Zone.EDGE -> if (edges) around += point
                OutlineZones.Zone.AROUND -> around += point
                OutlineZones.Zone.AWAY -> Unit
            }
        }
        val samples = zones.grid(GRID).map { (x, y) -> PointF(x.toFloat(), y.toFloat()) }
        for (point in depth(samples)) if (point != null) keep(point, edges = false)
        for (point in features()) keep(point, edges = true)
        return thinned(inside) to thinned(around)
    }

    /** Points in the direction of each of the [looks], plus every tracked feature. */
    fun toward(looks: List<PointF>): List<Point3d> = depth(looks).filterNotNull() + features()

    private fun thinned(points: List<Point3d>): List<Point3d> {
        if (points.size <= MOST) return points
        return List(MOST) { points[it * points.size / MOST] }
    }

    private fun features(): List<Point3d> = frame.acquirePointCloud().use { cloud ->
        val values = cloud.points
        List(values.remaining() / 4) { index ->
            val at = values.position() + index * 4
            if (values.get(at + 3) < FEATURE_CONFIDENCE) null
            else Point3d(values.get(at).toDouble(), values.get(at + 1).toDouble(), values.get(at + 2).toDouble())
        }.filterNotNull()
    }

    private fun depth(at: List<PointF>): List<Point3d?> {
        if (at.isEmpty()) return emptyList()
        return try {
            frame.acquireRawDepthImage16Bits().use { depth ->
                frame.acquireRawDepthConfidenceImage().use { confidence -> read(depth, confidence, at) }
            }
        } catch (_: NotYetAvailableException) { emptyList() }
          catch (_: IllegalStateException) { emptyList() } // Depth is not supported by this device.
    }

    private fun read(depth: Image, confidence: Image, at: List<PointF>): List<Point3d?> {
        val view = FloatArray(at.size * 2) { if (it % 2 == 0) at[it / 2].x else at[it / 2].y }
        val texture = FloatArray(view.size)
        frame.transformCoordinates2d(Coordinates2d.VIEW, view, Coordinates2d.TEXTURE_NORMALIZED, texture)
        val distances = depth.planes[0]
        val meters = distances.buffer.order(ByteOrder.LITTLE_ENDIAN)
        val trust = confidence.planes[0]
        return at.mapIndexed { index, point ->
            val column = (texture[index * 2] * depth.width).toInt()
            val row = (texture[index * 2 + 1] * depth.height).toInt()
            if (column !in 0 until depth.width || row !in 0 until depth.height ||
                (trust.buffer.get(row * trust.rowStride + column * trust.pixelStride).toInt() and 255) < DEPTH_CONFIDENCE)
                return@mapIndexed null
            val ray = direction(point) ?: return@mapIndexed null
            val size = sqrt(ray.x * ray.x + ray.y * ray.y + ray.z * ray.z)
            // Depth is measured along the axis of the camera, not along the ray.
            val facing = (ray.x * forward.x + ray.y * forward.y + ray.z * forward.z) / size
            val value = (meters.getShort(row * distances.rowStride + column * distances.pixelStride).toInt() and 0xFFFF) / 1000.0
            val along = if (facing > .2) value / facing else 0.0
            if (along !in NEAREST..FARTHEST) null
            else Point3d(eye.x + ray.x / size * along, eye.y + ray.y / size * along, eye.z + ray.z / size * along)
        }
    }
}
