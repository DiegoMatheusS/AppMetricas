package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/** Upright box around the object. [length] is always the larger horizontal side. */
data class ObjectBox(
    val centerX: Double, val centerZ: Double, val floorY: Double,
    val length: Double, val width: Double, val height: Double,
    val angleRadians: Double
) {
    /** Four floor corners followed by the four top corners, in the same order. */
    fun corners(): List<Point3d> = listOf(floorY, floorY + height).flatMap { y ->
        listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (a, b) ->
            val along = a * length / 2
            val across = b * width / 2
            Point3d(centerX + along * cos(angleRadians) - across * sin(angleRadians), y,
                centerZ + along * sin(angleRadians) + across * cos(angleRadians))
        }
    }
}

class ObjectScanResult(val box: ObjectBox, val points: ScanPoints)

/** Separates the chosen object from the floor and its neighbours, then measures it. */
object ObjectScanAnalysis {
    /** Samples closer than this to the support surface belong to the surface, not the object. */
    const val FLOOR_MARGIN = .02
    const val MAXIMUM_RADIUS = 1.5
    private const val LINK_CELL = .03f
    private const val SEED_REACH = .20
    private const val MINIMUM_POINTS = 60
    private const val FIT_SAMPLES = 4_000

    fun analyze(points: ScanPoints, seed: Point3d, floorY: Double): ObjectScanResult? {
        val candidates = (0 until points.size).filter {
            points.y(it) > floorY + FLOOR_MARGIN &&
                hypot(points.x(it) - seed.x, points.z(it) - seed.z) <= MAXIMUM_RADIUS
        }
        val selected = connectedToSeed(points, candidates, seed)
        if (selected.size < MINIMUM_POINTS) return null
        val cloud = points.select(selected)
        return fit(cloud, floorY)?.let { ObjectScanResult(it, cloud) }
    }

    private fun connectedToSeed(points: ScanPoints, candidates: List<Int>, seed: Point3d): IntArray {
        fun coordinate(value: Float) = floor(value / LINK_CELL).toInt()
        val occupied = HashMap<Long, MutableList<Int>>()
        candidates.forEach { occupied.getOrPut(gridKey(points.x(it), points.y(it), points.z(it), LINK_CELL)) { mutableListOf() } += it }
        fun distanceToSeed(index: Int): Double {
            val dx = points.x(index) - seed.x
            val dy = points.y(index) - seed.y
            val dz = points.z(index) - seed.z
            return dx * dx + dy * dy + dz * dz
        }
        val start = candidates.minByOrNull(::distanceToSeed)
            ?.takeIf { distanceToSeed(it) <= SEED_REACH * SEED_REACH } ?: return IntArray(0)
        val result = mutableListOf<Int>()
        val queue = ArrayDeque<Int>()
        queue += start
        occupied.remove(gridKey(points.x(start), points.y(start), points.z(start), LINK_CELL))?.let { result += it }
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val x = coordinate(points.x(current))
            val y = coordinate(points.y(current))
            val z = coordinate(points.z(current))
            for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
                val neighbours = occupied.remove(gridKey(x + dx, y + dy, z + dz)) ?: continue
                result += neighbours
                queue += neighbours.first()
            }
        }
        return result.toIntArray()
    }

    /** Smallest footprint over all rotations. A small tail is ignored on each side as noise. */
    private fun fit(cloud: ScanPoints, floorY: Double): ObjectBox? {
        val sample = cloud.limited(FIT_SAMPLES)
        val projected = FloatArray(sample.size)
        fun range(angle: Double): Pair<Double, Double> {
            val c = cos(angle)
            val s = sin(angle)
            for (i in projected.indices) projected[i] = (sample.x(i) * c + sample.z(i) * s).toFloat()
            projected.sort()
            val tail = (projected.size * .01).toInt()
            return projected[tail].toDouble() to projected[projected.lastIndex - tail].toDouble()
        }
        fun area(angle: Double): Double {
            val a = range(angle)
            val b = range(angle + PI / 2)
            return (a.second - a.first) * (b.second - b.first)
        }
        val coarse = (0 until 45).map { Math.toRadians(it * 2.0) }.minBy(::area)
        val angle = (-8..8).map { coarse + Math.toRadians(it * .25) }.minBy(::area)
        val along = range(angle)
        val across = range(angle + PI / 2)
        val heights = FloatArray(sample.size) { sample.y(it) }.apply { sort() }
        val height = heights[heights.lastIndex - (heights.size * .005).toInt()] - floorY
        val first = along.second - along.first
        val second = across.second - across.first
        if (minOf(first, second, height) < .01) return null
        val middleAlong = (along.first + along.second) / 2
        val middleAcross = (across.first + across.second) / 2
        val swap = second > first
        return ObjectBox(
            centerX = middleAlong * cos(angle) - middleAcross * sin(angle),
            centerZ = middleAlong * sin(angle) + middleAcross * cos(angle),
            floorY = floorY, length = maxOf(first, second), width = minOf(first, second), height = height,
            angleRadians = if (swap) angle + PI / 2 else angle
        )
    }
}

/** Which sides of the object the camera has already seen. */
class ObjectScanCoverage {
    private val seen = BooleanArray(SIDES)
    var seenFromAbove = false
        private set
    val sides: List<Boolean> get() = seen.toList()
    val count: Int get() = seen.count { it }
    val enough: Boolean get() = count >= ENOUGH_SIDES

    /** Camera position relative to the object centre, Y up. Returns the side being filmed. */
    fun mark(x: Double, y: Double, z: Double): Int {
        val side = sideOf(x, z)
        seen[side] = true
        if (Math.toDegrees(atan2(y, hypot(x, z))) >= ABOVE_DEGREES) seenFromAbove = true
        return side
    }

    fun clear() {
        seen.fill(false)
        seenFromAbove = false
    }

    companion object {
        const val SIDES = 12
        const val ENOUGH_SIDES = 6
        private const val ABOVE_DEGREES = 35.0

        fun sideOf(x: Double, z: Double): Int =
            floor((atan2(z, x) + PI) / (2 * PI) * SIDES).toInt().coerceIn(0, SIDES - 1)
    }
}
