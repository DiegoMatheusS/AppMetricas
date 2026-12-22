package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/** Centre of the screen as a ray in the world, Y up. */
class AimRay(val origin: Point3d, val direction: Point3d)

/** Where the aim touches the floor or the ceiling. */
class CornerAim(val point: RoomPoint, val onCeiling: Boolean, val distance: Double, val tooFar: Boolean)

/** Where the aim touches a wall. [oblique]: the wall is seen too much from the side to measure along it. */
class WallAim(val wall: Int, val point: WallPoint, val oblique: Boolean)

/**
 * Finds corners by crossing the aim with the floor and ceiling planes. It needs neither depth nor
 * texture on the walls, and the ceiling gives the corners that furniture hides on the floor.
 */
object RoomAim {
    /** Beyond this slope, one third of a degree already moves the corner by more than 6 cm. */
    private const val FARTHEST_SLOPE = 2.5
    private const val CEILING_REACH = .35
    /** Aiming at the edge of a wall often passes it by a little. */
    private const val PAST_EDGE = .25
    private val STEEPEST = sin(Math.toRadians(15.0))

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

    /** Nearest of the [walls] under the aim. With [only], the aim is taken to that wall even beyond its ends. */
    fun wall(ray: AimRay, walls: List<Pair<RoomPoint, RoomPoint>>, floorY: Double, height: Double, only: Int? = null): WallAim? {
        val flat = hypot(ray.direction.x, ray.direction.z)
        if (flat < 1e-6) return null
        return walls.mapIndexedNotNull { index, (a, b) ->
            if (only != null && index != only) return@mapIndexedNotNull null
            val length = a.distanceTo(b)
            val alongX = (b.x - a.x) / length
            val alongZ = (b.z - a.z) / length
            val across = ray.direction.x * alongZ - ray.direction.z * alongX
            if (abs(across) < 1e-6) return@mapIndexedNotNull null
            val travel = ((a.x - ray.origin.x) * alongZ - (a.z - ray.origin.z) * alongX) / across
            if (travel <= 0) return@mapIndexedNotNull null
            val along = (ray.origin.x + ray.direction.x * travel - a.x) * alongX +
                (ray.origin.z + ray.direction.z * travel - a.z) * alongZ
            val up = ray.origin.y + ray.direction.y * travel - floorY
            val outside = up !in -PAST_EDGE..height + PAST_EDGE || along !in -PAST_EDGE..length + PAST_EDGE
            if (only == null && outside) null
            else travel to WallAim(index, WallPoint(along.coerceIn(0.0, length), up.coerceIn(0.0, height)), abs(across) < flat * STEEPEST)
        }.minByOrNull { it.first }?.second
    }
}
