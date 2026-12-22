package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Checks horizontal surfaces against points that can be trusted, gathered from several camera
 * positions. ARCore may report the floor seen through a plain table, or a surface that does not
 * exist, and a wrong height changes the scale of everything measured on it.
 */
internal class LevelSurvey {
    private companion object {
        /** Standing still repeats the same errors, so a view counts only after moving this much. */
        const val STEP = .03
        const val MOST_VIEWS = 40
        const val FARTHEST = 3.5
        const val MIN_POINTS = 20
        const val MIN_VIEWS = 3
        /** A tracked surface this much weaker than the strongest one is still real, only less in view. */
        const val FAIR_SHARE = .3
        const val SAME_SURFACE = .04
        const val AROUND_OBJECT = .6
        const val BELOW_AIM = .03
        const val PAST_OBJECT = .05
        const val MIN_SHARE_PAST = .1
    }

    /** What holds an object; [support]: index of its tracked plane, or null when only points show it. */
    class Base(val height: Double, val support: Int?)

    private class Seen(val point: Point3d, val eye: Point3d, val tolerance: Double, val view: Int)

    private val seen = ArrayDeque<Seen>()
    private var view = 0
    private var lastEye: Point3d? = null

    fun clear() {
        seen.clear()
        view = 0
        lastEye = null
    }

    fun add(eye: Point3d, points: List<Point3d>) {
        if (points.isEmpty() || lastEye?.let { MeshGeometry.distance(it, eye) < STEP } == true) return
        lastEye = eye
        view++
        for (point in points) {
            val distance = MeshGeometry.distance(point, eye)
            if (distance <= FARTHEST) seen.addLast(Seen(point, eye, maxOf(.012, distance * .02), view))
        }
        while (seen.isNotEmpty() && seen.first().view <= view - MOST_VIEWS) seen.removeFirst()
    }

    /** Index of the lowest of the tracked [heights] that the points confirm, or null when none is. */
    fun floor(heights: List<Double>): Int? {
        val support = heights.map { confirmed(seen, it)?.size ?: 0 }
        val best = support.maxOrNull()?.takeIf { it > 0 } ?: return null
        val lowest = heights.indices.filter { support[it] > 0 && support[it] >= best * FAIR_SHARE }.minBy { heights[it] }
        // The same floor may be tracked in several pieces, a little apart: the best known one counts.
        return heights.indices.filter { abs(heights[it] - heights[lowest]) <= SAME_SURFACE }.maxBy { support[it] }
    }

    /**
     * Surface that holds the object aimed at in [target]. A tracked plane counts only when the points
     * around the object confirm it; a table that ARCore did not recognize is found by the points alone.
     */
    fun base(target: Point3d, heights: List<Double>): Base? {
        val around = seen.filter {
            it.point.y < target.y - BELOW_AIM && hypot(it.point.x - target.x, it.point.z - target.z) <= AROUND_OBJECT
        }
        val layer = strongest(around)?.takeIf { continuesPast(target, it) }
        val support = heights.map { height -> if (height < target.y - BELOW_AIM) confirmed(around, height)?.size ?: 0 else 0 }
        val best = support.indices.maxByOrNull { support[it] }?.takeIf { support[it] > 0 }
        val level = layer?.map { it.point.y }?.sorted()?.let { it[it.size / 2] }
        if (level == null || best != null && (abs(level - heights[best]) <= SAME_SURFACE || support[best] > layer.size))
            return best?.let { Base(heights[it], it) }
        return Base(level, null)
    }

    /** Points at [height], or null when they are too few, or come from too few positions, to be sure. */
    private fun confirmed(points: Collection<Seen>, height: Double): List<Seen>? =
        points.filter { abs(it.point.y - height) <= it.tolerance }
            .takeIf { found -> found.size >= MIN_POINTS && found.distinctBy { it.view }.size >= MIN_VIEWS }

    /** The horizontal surface with most points; a wall or the side of the object spreads over many heights. */
    private fun strongest(points: List<Seen>): List<Seen>? {
        val middle = points.groupingBy { Math.floorDiv((it.point.y * 1000).toInt(), 10) }.eachCount()
            .let { bins -> bins.keys.maxByOrNull { bin -> (-1..1).sumOf { bins[bin + it] ?: 0 } } } ?: return null
        return confirmed(points, (middle + .5) / 100)
    }

    /** A table goes on behind what stands on it; the seat of a chair ends at the back that is aimed at. */
    private fun continuesPast(target: Point3d, surface: List<Seen>): Boolean = surface.count {
        val aheadX = target.x - it.eye.x
        val aheadZ = target.z - it.eye.z
        (it.point.x - target.x) * aheadX + (it.point.z - target.z) * aheadZ > PAST_OBJECT * hypot(aheadX, aheadZ)
    } >= surface.size * MIN_SHARE_PAST
}
