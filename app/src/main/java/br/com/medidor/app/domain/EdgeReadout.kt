package br.com.medidor.app.domain

import kotlin.math.abs

/** Turns the measured edges into the main sizes of an object. */
internal object EdgeReadout {
    /** Cosine between edges that go the same way, such as the opposite sides of a box and the lines printed on it. */
    private const val PARALLEL = .97
    /** Of the edges in one direction, the ones that go from side to side of the object. */
    private const val ALMOST = .94
    private const val MOST_SIZES = 3

    /**
     * Up to three sizes of the object, from the largest: how long it is in each of the directions in
     * which most of its edges go.
     */
    fun sizes(edges: List<EdgeMap.Edge>): List<Double> {
        val directions = mutableListOf<MutableList<EdgeMap.Edge>>()
        for (edge in edges.filter { it.firm && it.whole }.sortedByDescending { it.length }) {
            val same = directions.firstOrNull { abs(dot(direction(it.first()), direction(edge))) > PARALLEL }
            if (same == null) directions += mutableListOf(edge) else same += edge
        }
        return directions.sortedByDescending { it.sumOf { it.length } }.take(MOST_SIZES).map { same ->
            val longest = same.first().length
            same.filter { it.length >= longest * ALMOST }.minBy { it.error }.length
        }.sortedDescending()
    }

    private fun direction(edge: EdgeMap.Edge) = unit(minus(edge.b, edge.a)) ?: Point3d(0.0, 0.0, 0.0)
}
