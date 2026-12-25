package br.com.medidor.app.domain

/**
 * Keeps only the edges of the object that was touched. The object is looked at again from other
 * places while the camera moves, and an edge belongs to it when most of the looks agree. It was
 * touched in the direction [ray] from [eye]; [distance] is only a first idea of how far it is.
 */
internal class EdgeFocus(private val eye: Point3d, private val ray: Point3d, private val distance: Double) {
    private companion object {
        const val MOST_LOOKS = 4
        const val SAMPLES = 16
        /** Part of an edge that has to be in the image for it to say anything. */
        const val IN_VIEW = .4
        /** Part of an edge that has to lie on the object: one of its own may be a little off its outline. */
        const val OWN = .7
        /** Shorter ones, compared with the longest of the object, are its details: letters, buttons, drawings. */
        const val DETAIL = .12
        /** A look in which less than this of the known edges is on the object is about another one. */
        const val SAME = .5
    }

    /** The object as it was in one image. */
    class Look(val view: EdgeView, val thing: TouchedObject)

    private val looks = ArrayDeque<Look>()
    /** The object was seen entire at least once. */
    val whole get() = looks.any { it.thing.whole }

    /** The touched point, as far away as the edges of the object, so it can be found from other places. */
    fun place(own: List<EdgeMap.Edge>): Point3d {
        val away = own.map { MeshGeometry.distance(it.middle, eye) }.sorted()
        return plus(eye, times(ray, if (away.isEmpty()) distance else away[away.size / 2]))
    }

    /** False when the look is about something else, such as what is now in front of the object. */
    fun add(look: Look, edges: List<EdgeMap.Edge>): Boolean {
        val shares = own(edges).mapNotNull { share(look, it.seenA, it.seenB) }
        if (shares.isNotEmpty() && shares.average() < SAME) return false
        looks += look
        // The first one stays: it is where the person touched.
        if (looks.size > MOST_LOOKS) looks.removeAt(1)
        return true
    }

    fun own(edges: List<EdgeMap.Edge>): List<EdgeMap.Edge> {
        val inside = edges.filter { belongs(it.seenA, it.seenB) }
        val longest = inside.maxOfOrNull { it.length } ?: return emptyList()
        return inside.filter { it.length >= longest * DETAIL }
    }

    fun belongs(a: Point3d, b: Point3d): Boolean {
        val shares = looks.mapNotNull { share(it, a, b) }
        return shares.isNotEmpty() && shares.average() >= OWN
    }

    /** How much of the visible part of a segment is on the object, or null when it is not in the image. */
    private fun share(look: Look, a: Point3d, b: Point3d): Double? {
        val places = (0 until SAMPLES).mapNotNull { look.view.place(plus(a, times(minus(b, a), (it + .5) / SAMPLES))) }
        if (places.size < SAMPLES * IN_VIEW) return null
        return places.count { (x, y) -> look.thing.reaches(x, y) } / places.size.toDouble()
    }
}
