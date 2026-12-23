package br.com.medidor.app.domain

import kotlin.math.abs

/**
 * How the model of a project stands in the camera, in meters from the spot where it was put. [x] goes to the right,
 * [z] toward the person who placed it and [up] away from the surface. [denominator] is the 50 of 1:50.
 */
internal data class ModelPlacement(
    val denominator: Double = 50.0, val turnDegrees: Double = 0.0,
    val x: Double = 0.0, val up: Double = 0.0, val z: Double = 0.0
) {
    val scale get() = 1 / denominator
    val isRealSize get() = denominator < 1.005

    /** Fine enough for a table, or for a plot of land. */
    val step get() = if (denominator > 10) .005 else .05

    fun resized(factor: Double) = copy(denominator = (denominator / factor).coerceIn(1.0, SMALLEST))
    fun turned(degrees: Double) = copy(turnDegrees = wrapped(turnDegrees + degrees))
    fun raised(meters: Double) = copy(up = (up + meters).coerceIn(-FARTHEST, FARTHEST))
    fun moved(right: Double, near: Double) =
        copy(x = (x + right).coerceIn(-FARTHEST, FARTHEST), z = (z + near).coerceIn(-FARTHEST, FARTHEST))

    /** On the spot itself, small enough for a table. */
    fun miniature(groundSideMeters: Double) = ModelPlacement(ModelScale.forTable(groundSideMeters).toDouble(), turnDegrees)

    /** The building starts in front of the spot. Around it, the person would end up inside. */
    fun realSize(depthMeters: Double) = ModelPlacement(1.0, turnDegrees, z = -depthMeters / 2)

    companion object {
        const val SMALLEST = 500.0
        private const val FARTHEST = 100.0

        private fun wrapped(degrees: Double): Double {
            val turn = degrees % 360
            return when { turn > 180 -> turn - 360; turn <= -180 -> turn + 360; else -> turn }
        }
    }
}

/** Finds a place for the model from where the camera looks, even when ARCore has not recognised any surface yet. */
internal object ModelSpot {
    /** From the camera of a person to the table in front of them, and to the ground. */
    private const val TABLE_BELOW = .45
    private const val GROUND_BELOW = 1.45
    /** Looking less downward than this, the supposed surface would be too far away. */
    private const val MIN_SLOPE = .12
    private const val FARTHEST = 60.0

    /** The point of the supposed surface that is in the middle of the screen, within reach. */
    fun guess(aim: AimRay, realSize: Boolean): Point3d {
        val level = aim.origin.y - if (realSize) GROUND_BELOW else TABLE_BELOW
        val near = if (realSize) 2.0 else .35
        val far = if (realSize) 12.0 else 1.5
        val direction = aim.direction
        val flat = Math.hypot(direction.x, direction.z)
        // Straight down or up there is no "ahead"; the spot stays under the camera.
        if (flat < 1e-6) return Point3d(aim.origin.x, level, aim.origin.z)
        val slope = -direction.y / flat
        val distance = if (slope < MIN_SLOPE) far else ((aim.origin.y - level) / slope).coerceIn(near, far)
        return Point3d(aim.origin.x + direction.x / flat * distance, level, aim.origin.z + direction.z / flat * distance)
    }

    /** How far the model goes along its surface, at the height [level], when a finger goes from one aim to the other. */
    fun drag(from: AimRay, to: AimRay, level: Double): Pair<Double, Double>? {
        val start = onLevel(from, level) ?: return null
        val end = onLevel(to, level) ?: return null
        return end.x - start.x to end.z - start.z
    }

    /** Null above the horizon, where a finger does not point at any part of the surface. */
    private fun onLevel(aim: AimRay, level: Double): Point3d? {
        if (abs(aim.direction.y) < 1e-6) return null
        val distance = (level - aim.origin.y) / aim.direction.y
        val flat = distance * Math.hypot(aim.direction.x, aim.direction.z)
        if (distance <= 0 || flat > FARTHEST) return null
        return Point3d(aim.origin.x + aim.direction.x * distance, level, aim.origin.z + aim.direction.z * distance)
    }
}
