package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max

/** Turns the measured edges into the values that are shown: steady ones, and the main sizes of an object. */
internal class EdgeReadout {
    companion object {
        /** A change smaller than this is not worth moving a digit on the screen. */
        private const val STEADY = .0015
        private const val STEADY_PART = .006
        private const val SHARE = .5
        /** Cosine between edges that go the same way, such as the opposite sides of a box and the lines printed on it. */
        private const val PARALLEL = .97
        /** Of the edges in one direction, the ones that go from side to side of the object. */
        private const val ALMOST = .94
        private const val MOST_SIZES = 3

        /**
         * Up to three sizes of the object, from the largest: how long it is in each of the directions in
         * which most of its edges go. [value] is the length that is shown for an edge.
         */
        fun sizes(edges: List<EdgeMap.Edge>, value: (EdgeMap.Edge) -> Double): List<Double> {
            val directions = mutableListOf<MutableList<EdgeMap.Edge>>()
            for (edge in edges.filter { it.firm && it.whole }.sortedByDescending(value)) {
                val same = directions.firstOrNull { abs(dot(direction(it.first()), direction(edge))) > PARALLEL }
                if (same == null) directions += mutableListOf(edge) else same += edge
            }
            return directions.sortedByDescending { it.sumOf(value) }.take(MOST_SIZES).map { same ->
                val longest = value(same.first())
                value(same.filter { value(it) >= longest * ALMOST }.minBy { it.error })
            }.sortedDescending()
        }

        private fun direction(edge: EdgeMap.Edge) = unit(minus(edge.b, edge.a)) ?: Point3d(0.0, 0.0, 0.0)
    }

    private var shown = emptyMap<Int, Double>()

    /** Value to show for each of the edges now, by id. */
    fun update(edges: List<EdgeMap.Edge>): Map<Int, Double> {
        shown = edges.associate { edge ->
            val before = shown[edge.id]
            edge.id to when {
                before == null -> edge.length
                abs(edge.length - before) <= max(STEADY, before * STEADY_PART) -> before
                else -> before + (edge.length - before) * SHARE
            }
        }
        return shown
    }

    fun reset() { shown = emptyMap() }
}
