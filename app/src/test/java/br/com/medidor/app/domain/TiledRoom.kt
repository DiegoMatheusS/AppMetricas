package br.com.medidor.app.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * A room with exact sizes, drawn as a camera would see it: a box of 30 x 20 x 15 cm on a floor with
 * tiles of 20 cm. The y axis goes up and everything is in meters.
 */
internal object TiledRoom {
    const val WIDTH = 640
    const val HEIGHT = 480
    private const val FOCAL = 500.0
    const val TILE = .2
    /** Half of the width of the joints. */
    const val JOINT = .004
    private const val FLOOR = 1.2
    val boxFrom = Point3d(-.13, 0.0, -.14)
    val boxTo = Point3d(.17, .15, .06)

    /** Straight edge that exists in the room. */
    class Real(val a: Point3d, val b: Point3d, val onBox: Boolean) {
        val length = MeshGeometry.distance(a, b)
    }

    private fun corner(x: Int, y: Int, z: Int) = Point3d(if (x == 0) boxFrom.x else boxTo.x, if (y == 0) boxFrom.y else boxTo.y, if (z == 0) boxFrom.z else boxTo.z)

    val edges: List<Real> = listOf(0, 1).flatMap { i ->
        listOf(0, 1).flatMap { j ->
            listOf(Real(corner(0, i, j), corner(1, i, j), true), Real(corner(i, 0, j), corner(i, 1, j), true), Real(corner(i, j, 0), corner(i, j, 1), true))
        }
    } + (-5..5).flatMap {
        val at = it * TILE + TILE / 2
        listOf(Real(Point3d(-FLOOR, 0.0, at), Point3d(FLOOR, 0.0, at), false), Real(Point3d(at, 0.0, -FLOOR), Point3d(at, 0.0, FLOOR), false))
    }

    /** A camera at [eye] that looks at the box. */
    class Camera(val eye: Point3d, target: Point3d = Point3d(0.0, .05, 0.0)) {
        private val forward = checkNotNull(unit(minus(target, eye)))
        private val right = checkNotNull(unit(cross(forward, Point3d(0.0, 1.0, 0.0))))
        private val down = cross(forward, right)

        fun ray(x: Double, y: Double) = checkNotNull(unit(plus(forward, plus(times(right, (x - WIDTH / 2) / FOCAL), times(down, (y - HEIGHT / 2) / FOCAL)))))

        fun pixel(point: Point3d): Pair<Double, Double>? {
            val from = minus(point, eye)
            val depth = dot(from, forward)
            return if (depth < .05) null else dot(from, right) / depth * FOCAL + WIDTH / 2 to dot(from, down) / depth * FOCAL + HEIGHT / 2
        }

        val image: IntArray by lazy { IntArray(WIDTH * HEIGHT) { brightness(eye, ray(it % WIDTH + .5, it / WIDTH + .5)) } }
        val view by lazy { EdgeView(eye, WIDTH, HEIGHT, ::ray, ::pixel) { x, y -> image[y * WIDTH + x] } }

        /** The box is in front of the point. */
        fun covered(point: Point3d) = box(eye, checkNotNull(unit(minus(point, eye)))).first < MeshGeometry.distance(point, eye) - .02

        /** Nothing is in front of the point. */
        fun sees(point: Point3d): Boolean {
            val away = MeshGeometry.distance(point, eye)
            return hit(eye, checkNotNull(unit(minus(point, eye)))) > away - .004
        }

        /** What the model answers: the visible part of each edge, a little out of place. */
        fun proposals(random: Random, noise: Double = 1.0): List<ImageEdge> = edges.mapNotNull { edge ->
            val seen = (0..100).filter { step ->
                val point = plus(edge.a, times(minus(edge.b, edge.a), step / 100.0))
                pixel(point)?.let { (x, y) -> x > 0 && y > 0 && x < WIDTH && y < HEIGHT } == true && sees(point)
            }
            val longest = seen.fold(mutableListOf<MutableList<Int>>()) { runs, step ->
                if (runs.lastOrNull()?.last() == step - 1) runs.last() += step else runs += mutableListOf(step)
                runs
            }.maxByOrNull { it.size } ?: return@mapNotNull null
            val (ax, ay) = checkNotNull(pixel(plus(edge.a, times(minus(edge.b, edge.a), longest.first() / 100.0))))
            val (bx, by) = checkNotNull(pixel(plus(edge.a, times(minus(edge.b, edge.a), longest.last() / 100.0))))
            fun off() = (random.nextDouble() * 2 - 1) * noise
            ImageEdge(ax + off(), ay + off(), bx + off(), by + off(), .5).takeIf { hypot(bx - ax, by - ay) > 20 }
        }
    }

    /** Places along [length] meters, from left to right, in front of the box and above it; a hand also goes up and down. */
    fun walk(length: Double, count: Int) = List(count) {
        val step = it / (count - 1.0)
        Camera(Point3d(length * (step - .5), .55 + length * .3 * sin(step * 2 * PI), .65))
    }

    /** The real edge that lies on a measured one, which may be 1.2 cm or 3% of the distance out of place. */
    fun real(edge: EdgeMap.Edge, eye: Point3d): Real? = edges.firstOrNull { real ->
        val direction = checkNotNull(unit(minus(real.b, real.a)))
        listOf(edge.a, edge.b).all { end ->
            val from = minus(end, real.a)
            val reach = maxOf(.012, .03 * MeshGeometry.distance(eye, end))
            norm(cross(from, direction)) < reach && dot(from, direction) in -reach..real.length + reach
        }
    }

    private fun hit(eye: Point3d, ray: Point3d): Double = minOf(floor(eye, ray), box(eye, ray).first)

    private fun floor(eye: Point3d, ray: Point3d) = if (ray.y < -1e-6) -eye.y / ray.y else 100.0

    /** Distance to the box and which of its faces is there. */
    private fun box(eye: Point3d, ray: Point3d): Pair<Double, Int> {
        var near = 0.0
        var far = 100.0
        var face = 0
        for ((index, axis) in listOf(Triple(eye.x, ray.x, boxFrom.x to boxTo.x), Triple(eye.y, ray.y, boxFrom.y to boxTo.y), Triple(eye.z, ray.z, boxFrom.z to boxTo.z)).withIndex()) {
            val (start, change, limits) = axis
            if (abs(change) < 1e-9) { if (start < limits.first || start > limits.second) return 100.0 to 0 else continue }
            val a = (limits.first - start) / change
            val b = (limits.second - start) / change
            if (minOf(a, b) > near) { near = minOf(a, b); face = index }
            far = minOf(far, maxOf(a, b))
        }
        return if (near <= 0 || near > far) 100.0 to 0 else near to face
    }

    private fun brightness(eye: Point3d, ray: Point3d): Int {
        val ground = floor(eye, ray)
        val (solid, face) = box(eye, ray)
        if (minOf(ground, solid) >= 100) return 235
        if (solid < ground) return listOf(70, 130, 100)[face]
        val at = plus(eye, times(ray, ground))
        if (abs(at.x) > FLOOR || abs(at.z) > FLOOR) return 235
        fun joint(value: Double): Double {
            val place = (value - TILE / 2) / TILE
            return abs(place - Math.round(place)) * TILE
        }
        return (if (minOf(joint(at.x), joint(at.z)) < JOINT) 90 else 200 + ((at.x * 37).roundToInt() + (at.z * 29).roundToInt()) % 6)
    }
}
