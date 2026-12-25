package br.com.medidor.app.ui

import android.graphics.PointF
import android.media.Image
import android.opengl.Matrix
import br.com.medidor.app.domain.MeshGeometry
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.YuvPicture
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import kotlin.math.abs

/** Where the camera was in one frame. It does not change, so an image analyzed later still fits it. */
internal class ArCameraView(
    val eye: Point3d, projection: FloatArray, view: FloatArray, val width: Int, val height: Int
) {
    private val toClip = FloatArray(16).also { Matrix.multiplyMM(it, 0, projection, 0, view, 0) }
    private val toWorld = FloatArray(16)
    val valid = Matrix.invertM(toWorld, 0, toClip, 0)
    /** World direction the camera points to. */
    val forward = Point3d(-view[2].toDouble(), -view[6].toDouble(), -view[10].toDouble())
    /** Pixels of the view per meter at a distance of one meter. */
    val scale = projection[5] * height / 2

    /** World direction, with unit length, of the camera ray through a point of the view. */
    fun direction(point: PointF): Point3d? {
        val x = point.x / width * 2 - 1
        val y = 1 - point.y / height * 2
        fun world(depth: Float): Point3d? {
            val output = FloatArray(4)
            Matrix.multiplyMV(output, 0, toWorld, 0, floatArrayOf(x, y, depth, 1f), 0)
            if (abs(output[3]) < 1e-9f) return null
            return Point3d((output[0] / output[3]).toDouble(), (output[1] / output[3]).toDouble(), (output[2] / output[3]).toDouble())
        }
        val near = world(-1f) ?: return null
        val far = world(.9f) ?: return null
        val size = MeshGeometry.distance(near, far)
        return Point3d((far.x - near.x) / size, (far.y - near.y) / size, (far.z - near.z) / size)
    }

    fun project(point: Point3d): PointF? {
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, toClip, 0, floatArrayOf(point.x.toFloat(), point.y.toFloat(), point.z.toFloat(), 1f), 0)
        val w = clip[3]
        if (w <= .05f) return null
        val x = (clip[0] / w + 1) * width / 2
        val y = (1 - clip[1] / w) * height / 2
        return if (x.isFinite() && y.isFinite()) PointF(x, y) else null
    }

    /** The part of a line that is in front of the camera, in the view; its ends may be outside the borders. */
    fun project(a: Point3d, b: Point3d): Pair<PointF, PointF>? {
        val nearA = ahead(a)
        val nearB = ahead(b)
        if (nearA < NEAREST && nearB < NEAREST) return null
        fun cut(from: Point3d, to: Point3d, near: Double, far: Double): Point3d {
            if (near >= NEAREST) return from
            val part = (NEAREST - near) / (far - near)
            return Point3d(from.x + (to.x - from.x) * part, from.y + (to.y - from.y) * part, from.z + (to.z - from.z) * part)
        }
        return (project(cut(a, b, nearA, nearB)) ?: return null) to (project(cut(b, a, nearB, nearA)) ?: return null)
    }

    private fun ahead(point: Point3d) =
        (point.x - eye.x) * forward.x + (point.y - eye.y) * forward.y + (point.z - eye.z) * forward.z

    private companion object {
        const val NEAREST = .06
    }
}

/** Camera image kept with the place it was taken from. */
internal class ArSnapshot(frame: Frame, image: Image, val view: ArCameraView) {
    val picture = YuvPicture(image.width, image.height, copy(image.planes[0]), copy(image.planes[1]), copy(image.planes[2]))
    /** The image is only scaled, rotated and cropped in the view, so three points describe the relation. */
    private val corners = FloatArray(6).also {
        frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,
            floatArrayOf(0f, 0f, image.width.toFloat(), 0f, 0f, image.height.toFloat()), Coordinates2d.VIEW, it)
    }

    fun toView(points: List<Pair<Double, Double>>): List<PointF> = points.map { (x, y) ->
        val right = (x / picture.width).toFloat()
        val down = (y / picture.height).toFloat()
        PointF(corners[0] + (corners[2] - corners[0]) * right + (corners[4] - corners[0]) * down,
            corners[1] + (corners[3] - corners[1]) * right + (corners[5] - corners[1]) * down)
    }

    fun toImage(point: PointF): Pair<Double, Double> {
        val rightX = (corners[2] - corners[0]).toDouble()
        val rightY = (corners[3] - corners[1]).toDouble()
        val downX = (corners[4] - corners[0]).toDouble()
        val downY = (corners[5] - corners[1]).toDouble()
        val x = (point.x - corners[0]).toDouble()
        val y = (point.y - corners[1]).toDouble()
        val size = rightX * downY - rightY * downX
        return (x * downY - y * downX) / size * picture.width to (rightX * y - rightY * x) / size * picture.height
    }

    private fun copy(plane: Image.Plane): YuvPicture.Plane {
        val source = plane.buffer.duplicate().apply { rewind() }
        return YuvPicture.Plane(ByteArray(source.remaining()).also(source::get), plane.rowStride, plane.pixelStride)
    }
}
