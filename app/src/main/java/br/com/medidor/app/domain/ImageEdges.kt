package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Straight edge seen in an image, in continuous pixels: the center of pixel (0, 0) is (0.5, 0.5). */
internal data class ImageEdge(
    val ax: Double, val ay: Double, val bx: Double, val by: Double, val score: Double,
    /** It was fitted to a brightness step, so it is precise to a fraction of a pixel. */
    val sharp: Boolean = false,
    /** The end touches the border of the image: the edge may go on outside it. */
    val openA: Boolean = false, val openB: Boolean = false,
    /** The end is where this edge meets another one. */
    val cornerA: Boolean = false, val cornerB: Boolean = false,
    /** The other edge ends there too, as at the corner of a table; an edge that is only hidden by something ends on the middle of it. */
    val tipA: Boolean = false, val tipB: Boolean = false,
    /** Brightness beside the edge, going from the first end to the other one. */
    val left: Double = 0.0, val right: Double = 0.0
) {
    val length = hypot(bx - ax, by - ay)
    private val dx = (bx - ax) / length
    private val dy = (by - ay) / length

    /** Distance of a point to the line, with sign, and its place along the line from the first end. */
    fun aside(x: Double, y: Double) = (x - ax) * dy - (y - ay) * dx
    fun along(x: Double, y: Double) = (x - ax) * dx + (y - ay) * dy

    /** Sine of the angle between both lines. */
    fun turn(other: ImageEdge) = dx * other.dy - dy * other.dx

    fun meet(other: ImageEdge): Pair<Double, Double>? {
        val sine = turn(other)
        if (abs(sine) < 1e-6) return null
        val s = ((other.ax - ax) * other.dy - (other.ay - ay) * other.dx) / sine
        return ax + s * dx to ay + s * dy
    }
}

/**
 * Turns the line segments proposed by the model into the edges of the scene: moved onto the exact
 * brightness step, without repetitions, with the pieces of one edge joined and the ends taken to
 * the corners where edges meet.
 */
internal object ImageEdges {
    /** Longest side of the image for which the distances below were chosen, in pixels. */
    private const val USUAL_SIZE = 640.0
    private const val MIN_SCORE = .12
    /** Shorter edges are details, such as letters; half of this length is enough for a piece of a longer one. */
    private const val SHORTEST = 26.0
    private const val REFINE_REACH = 4.0
    private const val SAME_LINE = 2.2
    /** The model repeats an uncertain edge several times around the place where it is. */
    private const val REPEATED = 11.0
    private const val CORNER_REACH = 9.0
    private const val BORDER = 5.0
    private const val MOST = 90
    private const val SIDE_SAMPLES = 16

    fun find(
        proposals: List<ImageEdge>, width: Int, height: Int, luma: (x: Int, y: Int) -> Int
    ): List<ImageEdge> {
        val scale = max(width, height) / USUAL_SIZE
        val refined = proposals.asSequence()
            .filter { it.score >= MIN_SCORE && it.length >= SHORTEST * scale * .6 }
            .sortedByDescending { it.score }.take(MOST * 2)
            .mapNotNull { inside(it, width, height) }
            .map { refine(it, width, height, REFINE_REACH * scale, luma) }.toList()
        val kept = mutableListOf<ImageEdge>()
        for (edge in refined) {
            val same = kept.indexOfFirst { continues(it, edge, scale) }
            if (same >= 0) {
                kept[same] = refine(joined(kept[same], edge), width, height, REFINE_REACH * scale / 2, luma)
                continue
            }
            if (kept.none { repeats(it, edge, scale) }) kept += edge
        }
        val long = kept.filter { it.length >= SHORTEST * scale }.take(MOST)
        return long.map { withCorners(it, long, scale) }.map { edge ->
            edge.copy(openA = atBorder(edge.ax, edge.ay, width, height, scale), openB = atBorder(edge.bx, edge.by, width, height, scale))
        }.filter { it.length >= SHORTEST * scale }.map { withSides(it, width, height, scale, luma) }
    }

    /** The edge that is really in the image close to [expected], or null when there is none. */
    fun follow(expected: ImageEdge, width: Int, height: Int, reach: Double, luma: (x: Int, y: Int) -> Int): ImageEdge? {
        val scale = max(width, height) / USUAL_SIZE
        val visible = inside(expected, width, height)?.takeIf { it.length >= SHORTEST * scale * .6 } ?: return null
        return refine(visible, width, height, reach, luma).takeIf { it.sharp }?.let { withSides(it, width, height, scale, luma) }
    }

    private fun withSides(edge: ImageEdge, width: Int, height: Int, scale: Double, luma: (Int, Int) -> Int): ImageEdge {
        val away = 4 * scale
        fun beside(side: Double): Double {
            var sum = 0.0
            var count = 0
            for (step in 1..SIDE_SAMPLES) {
                val part = step / (SIDE_SAMPLES + 1.0)
                val x = (edge.ax + (edge.bx - edge.ax) * part + (edge.by - edge.ay) / edge.length * away * side).toInt()
                val y = (edge.ay + (edge.by - edge.ay) * part - (edge.bx - edge.ax) / edge.length * away * side).toInt()
                if (x !in 0 until width || y !in 0 until height) continue
                sum += luma(x, y)
                count++
            }
            return if (count == 0) 0.0 else sum / count
        }
        return edge.copy(left = beside(1.0), right = beside(-1.0))
    }

    private fun refine(edge: ImageEdge, width: Int, height: Int, reach: Double, luma: (Int, Int) -> Int): ImageEdge {
        val (a, b) = ContourEdgeRefinement.refineEdge(edge.ax to edge.ay, edge.bx to edge.by, width, height, max(reach, 1.5), luma)
            ?: return edge.copy(sharp = false)
        return ImageEdge(a.first, a.second, b.first, b.second, edge.score, sharp = true)
    }

    /** The part of the segment that is inside the image. */
    private fun inside(edge: ImageEdge, width: Int, height: Int): ImageEdge? {
        var from = 0.0
        var to = 1.0
        for ((start, change, limit) in listOf(Triple(edge.ax, edge.bx - edge.ax, width), Triple(edge.ay, edge.by - edge.ay, height))) {
            if (abs(change) < 1e-9) { if (start < 0 || start > limit) return null else continue }
            val enters = (0 - start) / change
            val leaves = (limit - start) / change
            from = max(from, min(enters, leaves))
            to = min(to, max(enters, leaves))
        }
        if (to - from < .05) return null
        fun x(t: Double) = edge.ax + (edge.bx - edge.ax) * t
        fun y(t: Double) = edge.ay + (edge.by - edge.ay) * t
        return edge.copy(ax = x(from), ay = y(from), bx = x(to), by = y(to))
    }

    /** Both are pieces of one straight edge that touch, overlap or almost do. */
    private fun continues(edge: ImageEdge, other: ImageEdge, scale: Double): Boolean {
        if (abs(edge.turn(other)) > .05) return false
        val long = if (edge.length >= other.length) edge else other
        val short = if (long === edge) other else edge
        if (abs(long.aside(short.ax, short.ay)) > SAME_LINE * scale || abs(long.aside(short.bx, short.by)) > SAME_LINE * scale) return false
        val places = listOf(long.along(short.ax, short.ay), long.along(short.bx, short.by))
        val gap = max(places.min() - long.length, -places.max())
        return gap <= max(8 * scale, short.length * .12)
    }

    private fun joined(edge: ImageEdge, other: ImageEdge): ImageEdge {
        val ends = listOf(edge.ax to edge.ay, edge.bx to edge.by, other.ax to other.ay, other.bx to other.by)
        val base = if (edge.length >= other.length) edge else other
        val first = ends.minBy { (x, y) -> base.along(x, y) }
        val last = ends.maxBy { (x, y) -> base.along(x, y) }
        return ImageEdge(first.first, first.second, last.first, last.second, max(edge.score, other.score))
    }

    /** A weaker answer beside a stronger one, about the same edge. */
    private fun repeats(edge: ImageEdge, other: ImageEdge, scale: Double): Boolean {
        val near = if (other.score < edge.score * .65) REPEATED else SAME_LINE * 1.5
        if (abs(edge.turn(other)) > .12) return false
        val from = edge.along(other.ax, other.ay)
        val to = edge.along(other.bx, other.by)
        val shared = min(edge.length, max(from, to)) - max(0.0, min(from, to))
        if (shared < other.length * .5) return false
        return min(abs(edge.aside(other.ax, other.ay)), abs(edge.aside(other.bx, other.by))) <= near * scale &&
            abs(edge.aside((other.ax + other.bx) / 2, (other.ay + other.by) / 2)) <= near * scale
    }

    private fun withCorners(edge: ImageEdge, all: List<ImageEdge>, scale: Double): ImageEdge {
        val reach = max(CORNER_REACH * scale, min(edge.length * .08, CORNER_REACH * scale * 2))
        fun corner(x: Double, y: Double) = all.mapNotNull { other ->
            if (other === edge || abs(edge.turn(other)) < .25) return@mapNotNull null
            val meeting = edge.meet(other) ?: return@mapNotNull null
            val place = other.along(meeting.first, meeting.second)
            if (place < -reach || place > other.length + reach) null
            else meeting to (min(abs(place), abs(place - other.length)) <= reach)
        }.filter { (at, _) -> hypot(at.first - x, at.second - y) <= reach }.let { found ->
            val (at, _) = found.minByOrNull { (at, _) -> hypot(at.first - x, at.second - y) } ?: return@let null
            at to found.any { it.second }
        }
        val (a, tipA) = corner(edge.ax, edge.ay) ?: (null to false)
        val (b, tipB) = corner(edge.bx, edge.by) ?: (null to false)
        if (a != null && b != null && hypot(a.first - b.first, a.second - b.second) < 1) return edge
        return edge.copy(ax = a?.first ?: edge.ax, ay = a?.second ?: edge.ay, bx = b?.first ?: edge.bx, by = b?.second ?: edge.by,
            cornerA = a != null, cornerB = b != null, tipA = tipA, tipB = tipB)
    }

    private fun atBorder(x: Double, y: Double, width: Int, height: Int, scale: Double) =
        min(min(x, y), min(width - x, height - y)) < BORDER * scale
}
