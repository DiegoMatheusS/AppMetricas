package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A convex shape on the floor, as its corners in order. They may turn either way. */
internal typealias ConvexShape = List<PlanPixel>

/** Pieces of a millimeter are leftovers of rounding. */
private const val SHORTEST = .001

/** How far from a face to look when asking what is on each side of it. */
private const val SKIN = .0001

/** Where the shape would balance, no matter how many corners each part of it has. */
internal fun ConvexShape.center(): PlanPixel {
    val corner = first()
    var twice = 0.0
    var sum = PlanPixel(0.0, 0.0)
    for (side in sides()) {
        val start = side.start - corner
        val end = side.end - corner
        val part = start.cross(end)
        twice += part
        sum += (start + end) * part
    }
    return if (abs(twice) < 1e-9) reduce(PlanPixel::plus) * (1.0 / size) else corner + sum * (1 / (3 * twice))
}

internal fun ConvexShape.area(): Double = abs(sides().sumOf { it.start.cross(it.end) }) / 2

/** Length and breadth of the narrowest rectangle around the shape. */
internal fun ConvexShape.extent(): Pair<Double, Double> = sides().mapNotNull { it.vector.unit() }.map { along ->
    val across = along.normal()
    maxOf(along::dot) - minOf(along::dot) to maxOf(across::dot) - minOf(across::dot)
}.minBy { it.first * it.second }.let { (a, b) -> max(a, b) to min(a, b) }

/** The smallest convex shape around the points. */
internal fun List<PlanPixel>.convexHull(): ConvexShape {
    val sorted = distinct().sortedWith(compareBy({ it.x }, { it.y }))
    fun half(points: List<PlanPixel>): List<PlanPixel> {
        val chain = ArrayList<PlanPixel>()
        for (point in points) {
            while (chain.size > 1 && (chain.last() - chain[chain.size - 2]).cross(point - chain.last()) <= 0) chain.removeAt(chain.size - 1)
            chain += point
        }
        return chain.dropLast(1)
    }
    return half(sorted) + half(sorted.reversed())
}

internal fun ConvexShape.sides(): List<PixelSegment> = indices.map { PixelSegment(this[it], this[(it + 1) % size]) }

/** Unit vector that leaves the shape through one of its [sides]. */
internal fun ConvexShape.outward(side: PixelSegment): PlanPixel? =
    side.vector.unit()?.normal()?.let { if (it.dot(center() - side.start) > 0) it * -1.0 else it }

/** Not named contains, which for a list of corners asks if the point is one of them. */
internal fun ConvexShape.covers(point: PlanPixel): Boolean =
    sides().all { side -> outward(side)?.let { it.dot(point - side.start) <= 0 } ?: true }

/** [direction] goes from one shape to another. A negative [gap] is how much they overlap along it. */
internal class Separation(val direction: PlanPixel, val gap: Double)

/** The direction that keeps two shapes farthest apart or, when they overlap, the shortest way out. */
internal fun ConvexShape.separationTo(other: ConvexShape): Separation {
    fun along(direction: PlanPixel) = Separation(direction, other.minOf(direction::dot) - maxOf(direction::dot))
    // Most walls follow the edges of the plan, where the answer is immediate.
    val straight = Axes.map(::along).maxBy { it.gap }
    if (straight.gap >= 0) return straight
    return (sides() + other.sides()).mapNotNull { it.vector.unit()?.normal() }
        .flatMap { listOf(along(it), along(it * -1.0)) }.maxByOrNull { it.gap } ?: straight
}

private val Axes = listOf(PlanPixel(1.0, 0.0), PlanPixel(-1.0, 0.0), PlanPixel(0.0, 1.0), PlanPixel(0.0, -1.0))

/** What is left of a shape outside [other], in convex pieces. */
internal fun ConvexShape.without(other: ConvexShape): List<ConvexShape> {
    if (separationTo(other).gap > -SHORTEST) return listOf(this)
    val pieces = mutableListOf<ConvexShape>()
    var rest = this
    for (side in other.sides()) {
        val outward = other.outward(side) ?: continue
        pieces += rest.cut(side.start, outward)
        rest = rest.cut(side.start, outward * -1.0)
        if (rest.isEmpty()) break
    }
    return pieces.filter { it.size > 2 && it.thickness() > SHORTEST }
}

/** The same area in pieces that do not overlap. */
internal fun List<ConvexShape>.disjoint(): List<ConvexShape> = fold(emptyList()) { placed, shape ->
    placed + placed.fold(listOf(shape)) { left, other -> left.flatMap { it.without(other) } }
}

/** The part of the shape on the side of [origin] pointed by [direction]. */
private fun ConvexShape.cut(origin: PlanPixel, direction: PlanPixel): ConvexShape = sides().flatMap { (a, b) ->
    val from = (a - origin).dot(direction)
    val to = (b - origin).dot(direction)
    val crossing = if (from * to < 0) a + (b - a) * (from / (from - to)) else null
    listOfNotNull(a.takeIf { from >= 0 }, crossing)
}

private fun ConvexShape.thickness(): Double =
    sides().mapNotNull { side -> outward(side)?.let { out -> maxOf { -out.dot(it - side.start) } } }.minOrNull() ?: 0.0

/** For each shape, the stretches of its sides that are not hidden where shapes touch or overlap. */
internal fun List<ConvexShape>.visibleSides(): List<List<PixelSegment>> {
    val boxes = map(::Box)
    return mapIndexed { index, shape ->
        val near = indices.filter { it != index && boxes[it].touches(boxes[index]) }
        shape.sides().flatMap { side ->
            val outward = shape.outward(side)?.let { it * SKIN } ?: return@flatMap emptyList()
            side.uncovered(near.flatMap { other ->
                listOfNotNull(
                    PixelSegment(side.start + outward, side.end + outward).coveredBy(this[other]),
                    // When two shapes share a face, only the first one keeps it.
                    if (other < index) PixelSegment(side.start - outward, side.end - outward).coveredBy(this[other]) else null
                )
            })
        }
    }
}

private class Box(shape: ConvexShape) {
    private val left = shape.minOf { it.x } - SHORTEST
    private val right = shape.maxOf { it.x } + SHORTEST
    private val top = shape.minOf { it.y } - SHORTEST
    private val bottom = shape.maxOf { it.y } + SHORTEST
    fun touches(other: Box) = left <= other.right && other.left <= right && top <= other.bottom && other.top <= bottom
}

/** The part of a segment inside a shape, as fractions of its length. */
private fun PixelSegment.coveredBy(shape: ConvexShape): ClosedFloatingPointRange<Double>? {
    var from = 0.0
    var to = 1.0
    for (side in shape.sides()) {
        val outward = shape.outward(side) ?: continue
        val a = -(start - side.start).dot(outward)
        val b = -(end - side.start).dot(outward)
        if (a <= 0 && b <= 0) return null
        if (a < 0) from = max(from, a / (a - b)) else if (b < 0) to = min(to, a / (a - b))
    }
    return if (to > from) from..to else null
}

private fun PixelSegment.uncovered(hidden: List<ClosedFloatingPointRange<Double>>): List<PixelSegment> {
    val visible = mutableListOf<PixelSegment>()
    var from = 0.0
    // Shapes that meet at a corner hide less than a millimeter of each other, which must not open the corner.
    val covers = hidden.filter { (it.endInclusive - it.start) * vector.length > SHORTEST }.sortedBy { it.start }
    for (range in covers + listOf(1.0..1.0)) {
        val part = PixelSegment(at(from), at(min(range.start, 1.0)))
        if (range.start > from && part.vector.length > SHORTEST) visible += part
        from = max(from, range.endInclusive)
    }
    return visible
}

/**
 * The order in which to paint blocks that stand on the same floor, whatever the side they are seen from. Shapes that do
 * not overlap can always be sorted this way, so no wall ever shows through another one.
 */
internal class PaintOrder(private val shapes: List<ConvexShape>) {
    /** For each pair, a direction from the first shape to the second one that keeps them apart. */
    private val apart = Array(shapes.size) { second ->
        Array(second) { first -> shapes[first].separationTo(shapes[second]).direction }
    }

    /** Indices of the shapes, the farthest from the viewer first. [toward] points to the viewer. */
    fun seenFrom(toward: PlanPixel): List<Int> {
        val across = toward.normal()
        val left = shapes.map { shape -> shape.minOf(across::dot) }
        val right = shapes.map { shape -> shape.maxOf(across::dot) }
        /** Positive when [second] can hide [first], negative the other way round, zero when neither can. */
        fun hides(first: Int, second: Int): Double {
            if (min(right[first], right[second]) - max(left[first], left[second]) < SHORTEST) return 0.0
            return if (first < second) apart[second][first].dot(toward) else -apart[first][second].dot(toward)
        }
        val waiting = IntArray(shapes.size) { shape -> shapes.indices.count { it != shape && hides(it, shape) > 0 } }
        val ready = ArrayDeque(shapes.indices.filter { waiting[it] == 0 })
        val order = mutableListOf<Int>()
        while (order.size < shapes.size) {
            // Rounding could leave a circle of shapes that wait for each other. The one that waits least goes first.
            val next = ready.removeFirstOrNull() ?: waiting.indices.filter { waiting[it] > 0 }.minBy { waiting[it] }
            order += next
            waiting[next] = PAINTED
            for (shape in shapes.indices) if (waiting[shape] > 0 && hides(next, shape) > 0 && --waiting[shape] == 0) ready += shape
        }
        return order
    }

    private companion object { const val PAINTED = -1 }
}
