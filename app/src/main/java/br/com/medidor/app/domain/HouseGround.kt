package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The ground of a storey, wherever the house is, even where the walls do not close a room: a porch, a garage or a wall
 * that the reading missed. A place is outside only when, from there, one of the four corners of the horizon has no wall.
 * Recesses in a corner of the house therefore stay out, and everything between walls is in.
 */
internal object HouseGround {
    /** Lines closer than this are the same line. */
    private const val SAME = 1e-6

    /** With less of its rectangle covered than this, the drawing is only a beginning, such as two walls in an L. */
    private const val BARELY_COVERED = .1

    /** A stretch from [top] to [bottom], with its left and right ends at both. */
    private class Band(val top: Double, val bottom: Double, val left: Pair<Double, Double>, val right: Pair<Double, Double>) {
        val area get() = (bottom - top) * (right.first - left.first + right.second - left.second) / 2
        val corners get() = listOf(PlanPixel(left.first, top), PlanPixel(right.first, top),
            PlanPixel(right.second, bottom), PlanPixel(left.second, bottom))
    }

    /** Outlines that do not overlap, in the same units as the lines of the walls. Empty for walls along a single line. */
    fun under(walls: List<PixelSegment>): List<List<PlanPixel>> {
        // The corners of the horizon follow the house, which can be crooked in the image.
        val along = walls.maxByOrNull { it.vector.length }?.vector?.unit() ?: return emptyList()
        val across = along.normal()
        val turned = walls.map { wall ->
            fun turn(point: PlanPixel) = PlanPixel(point.dot(along), point.dot(across))
            PixelSegment(turn(wall.start), turn(wall.end))
        }
        val ends = turned.flatMap { listOf(it.start, it.end) }
        val whole = Band(ends.minOf { it.y }, ends.maxOf { it.y },
            ends.minOf { it.x }.let { it to it }, ends.maxOf { it.x }.let { it to it })
        if (whole.area < SAME) return emptyList()
        val bands = bands(turned)
        val outlines = if (bands.sumOf { it.area } < whole.area * BARELY_COVERED) listOf(whole.corners) else outlines(bands)
        return outlines.map { outline -> outline.map { along * it.x + across * it.y } }
    }

    private fun bands(walls: List<PixelSegment>): List<Band> {
        val levels = levels(walls)
        return levels.zipWithNext().filter { (top, bottom) -> bottom - top > SAME }.mapNotNull { (top, bottom) ->
            // Nothing bends inside a band, so two places in it tell where its sides start and end.
            val (leftA, rightA) = reach(walls, top + (bottom - top) / 4)
            val (leftB, rightB) = reach(walls, bottom - (bottom - top) / 4)
            if (rightA - leftA < SAME && rightB - leftB < SAME) return@mapNotNull null
            fun ends(a: Double, b: Double) = a - (b - a) / 2 to b + (b - a) / 2
            Band(top, bottom, ends(leftA, leftB), ends(rightA, rightB))
        }
    }

    /** Every height where a side of the ground can bend. */
    private fun levels(walls: List<PixelSegment>): List<Double> {
        val ends = walls.flatMap { listOf(it.start, it.end) }
        val slanted = walls.filter { abs(it.vector.x) > SAME && abs(it.vector.y) > SAME }
        val passing = slanted.flatMap { wall ->
            ends.map { (it.x - wall.start.x) / wall.vector.x }.filter { it > 0 && it < 1 }.map { wall.at(it).y }
        }
        val crossings = slanted.flatMapIndexed { index, a ->
            slanted.drop(index + 1).mapNotNull { b ->
                val cross = a.vector.cross(b.vector)
                if (cross == 0.0) return@mapNotNull null
                val onA = (b.start - a.start).cross(b.vector) / cross
                val onB = (b.start - a.start).cross(a.vector) / cross
                if (onA in 0.0..1.0 && onB in 0.0..1.0) a.at(onA).y else null
            }
        }
        return (ends.map { it.y } + passing + crossings).sorted()
            .fold(mutableListOf()) { kept, y -> if (kept.isEmpty() || y - kept.last() > SAME) kept += y; kept }
    }

    /** From where to where there are walls both above and below, on each side. The end comes first when there is nothing. */
    private fun reach(walls: List<PixelSegment>, y: Double): Pair<Double, Double> {
        val above = mutableListOf<Double>()
        val below = mutableListOf<Double>()
        walls.forEach { wall ->
            listOf(wall.start, wall.end).forEach { (if (it.y <= y) above else below) += it.x }
            if ((wall.start.y <= y) != (wall.end.y <= y)) {
                val here = wall.at((y - wall.start.y) / wall.vector.y).x
                above += here
                below += here
            }
        }
        return max(above.min(), below.min()) to min(above.max(), below.max())
    }

    /** Joins the bands that touch, down the right side and back up the left one. */
    private fun outlines(bands: List<Band>): List<List<PlanPixel>> {
        val groups = mutableListOf<MutableList<Band>>()
        bands.forEach { band ->
            val last = groups.lastOrNull()?.last()
            val touches = last != null && band.top - last.bottom < 2 * SAME &&
                min(last.right.second, band.right.first) - max(last.left.second, band.left.first) > SAME
            if (touches) groups.last() += band else groups += mutableListOf(band)
        }
        return groups.map { group ->
            val right = group.flatMap { listOf(PlanPixel(it.right.first, it.top), PlanPixel(it.right.second, it.bottom)) }
            val left = group.flatMap { listOf(PlanPixel(it.left.first, it.top), PlanPixel(it.left.second, it.bottom)) }
            (right + left.reversed()).withoutStraightCorners()
        }.filter { it.size > 2 }
    }

    private fun List<PlanPixel>.withoutStraightCorners(): List<PlanPixel> {
        val kept = mutableListOf<PlanPixel>()
        forEach { point ->
            if (kept.isNotEmpty() && kept.last().distanceTo(point) < 2 * SAME) return@forEach
            while (kept.size > 1 && PixelSegment(kept[kept.size - 2], point).distanceTo(kept.last()) < SAME) kept.removeAt(kept.lastIndex)
            kept += point
        }
        return kept
    }
}
