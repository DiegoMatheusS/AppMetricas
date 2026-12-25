package br.com.medidor.app.domain

/** [points] of the scene whose place is known, in the directions where a [view] sees them. */
internal class KnownPlaces(private val view: EdgeView, points: List<Point3d>) {
    private companion object {
        /** Largest angle, in radians, from an edge to the points that tell how far it may be. */
        const val BESIDE = .12
        const val MOST = 7
    }

    private class Place(val ray: Point3d, val distance: Double)
    private val places = points.mapNotNull { point ->
        view.place(point)?.let { unit(minus(point, view.eye)) }?.let { Place(it, MeshGeometry.distance(point, view.eye)) }
    }

    /** Distance of what is closest to the edge in the image, or null when nothing is known there. */
    fun beside(sight: EdgeSight): Double? {
        val near = places.mapNotNull { place ->
            val along = sight.along(place.ray).coerceIn(0.0, 1.0)
            val apart = angle(place.ray, plus(times(sight.a, 1 - along), times(sight.b, along)))
            if (apart > BESIDE) null else apart to place.distance
        }.sortedBy { it.first }.take(MOST).map { it.second }.sorted()
        // Where an object ends there are points of it and of what is behind; the edge is its own.
        return if (near.isEmpty()) null else near[near.size * 2 / 5]
    }
}
