package br.com.medidor.app.domain

/** Points marked one after the other by the person: the ruler adds up the stretches between them. */
internal object MeasurementPath {
    /** Enough for a whole room with recesses, and still light to draw and check on every frame. */
    const val MOST_POINTS = 40
    private const val SHORTEST = .01

    /** Length of each stretch in meters, or nothing while the points do not make a measurement. */
    fun stretches(points: List<Point3d>): List<Double> =
        points.zipWithNext(MeshGeometry::distance)
            .takeIf { sides -> sides.all(Double::isFinite) && sides.sum() >= SHORTEST }.orEmpty()
}
