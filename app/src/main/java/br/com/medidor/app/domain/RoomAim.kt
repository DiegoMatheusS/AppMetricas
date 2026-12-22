package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot

/** Centre of the screen as a ray in the world, Y up. */
class AimRay(val origin: Point3d, val direction: Point3d)

/** Where the aim touches the floor or the ceiling. */
class CornerAim(val point: RoomPoint, val onCeiling: Boolean, val distance: Double, val tooFar: Boolean)

/**
 * Finds corners by crossing the aim with the floor and ceiling planes. It needs neither depth nor
 * texture on the walls, and the ceiling gives the corners that furniture hides on the floor.
 */
object RoomAim {
    /** Beyond this slope, one third of a degree already moves the corner by more than 6 cm. */
    private const val FARTHEST_SLOPE = 2.5
    private const val CEILING_REACH = .35

    fun corner(ray: AimRay, floorY: Double, ceilingY: Double?): CornerAim? {
        val upward = ray.direction.y > 0
        val target = if (upward) ceilingY ?: return null else floorY
        val gap = target - ray.origin.y
        if (abs(ray.direction.y) < 1e-4 || gap * ray.direction.y <= 0) return null
        val travel = gap / ray.direction.y
        val x = ray.direction.x * travel
        val z = ray.direction.z * travel
        val sideways = hypot(x, z)
        return CornerAim(RoomPoint(ray.origin.x + x, ray.origin.z + z), upward,
            hypot(sideways, gap), sideways > abs(gap) * FARTHEST_SLOPE)
    }

    /** Height where the aim passes the vertical line above [corner], or null when it misses the line. */
    fun heightAbove(ray: AimRay, corner: RoomPoint, floorY: Double): Double? {
        val flat = ray.direction.x * ray.direction.x + ray.direction.z * ray.direction.z
        if (flat < 1e-6) return null
        val dx = corner.x - ray.origin.x
        val dz = corner.z - ray.origin.z
        val travel = (dx * ray.direction.x + dz * ray.direction.z) / flat
        if (travel <= 0) return null
        val miss = hypot(ray.origin.x + ray.direction.x * travel - corner.x, ray.origin.z + ray.direction.z * travel - corner.z)
        if (miss > CEILING_REACH) return null
        return (ray.origin.y + ray.direction.y * travel - floorY).takeIf { it > 0 }
    }
}
