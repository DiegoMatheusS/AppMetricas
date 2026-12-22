package br.com.medidor.app.domain

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A point as the viewer sees it: to the right, downwards, and how far away. */
internal data class SeenPoint(val right: Double, val down: Double, val distance: Double)

/**
 * A viewer who circles above a model with x to the right, y away and z up. [yaw] turns the model counterclockwise as
 * seen from above, and [elevation] goes from the horizon (0) to straight above it. Both are in radians.
 */
internal class OrbitCamera(yaw: Double, elevation: Double, private val center: Point3d) {
    private val turnCos = cos(yaw)
    private val turnSin = sin(yaw)
    private val tiltCos = cos(elevation)
    private val tiltSin = sin(elevation)

    fun see(point: Point3d): SeenPoint {
        val x = point.x - center.x
        val y = point.y - center.y
        val up = point.z - center.z
        val away = x * turnSin + y * turnCos
        return SeenPoint(x * turnCos - y * turnSin, -away * tiltSin - up * tiltCos, away * tiltCos - up * tiltSin)
    }
}

/** The ball around a model. It takes the same room on the screen from every side, so turning does not resize it. */
internal class ModelBounds(faces: List<ModelFace>) {
    private val points = faces.flatMap { it.corners }
    val center: Point3d
    val radius: Double

    init {
        require(points.isNotEmpty())
        center = Point3d(middle { it.x }, middle { it.y }, middle { it.z })
        radius = points.maxOf {
            val x = it.x - center.x
            val y = it.y - center.y
            val z = it.z - center.z
            sqrt(x * x + y * y + z * z)
        }
    }

    private fun middle(value: (Point3d) -> Double) = (points.minOf(value) + points.maxOf(value)) / 2
}
