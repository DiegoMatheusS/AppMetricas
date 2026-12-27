package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Holds still what the ruler in Auto shows. The model finds an edge in one image, overlooks it in
 * the next and sees only a half of it in another; here each edge stays in one place from the first
 * time it is sure. A measured edge keeps its length, and one that cannot be measured yet is only a
 * line. An edge changes when several images in a row show that it was wrong, and goes away when the
 * image no longer has it. Used from a single thread.
 */
internal class EdgeKeeper {
    private companion object {
        const val MOST_EDGES = 160
        const val MOST_LINES = 48
        /** Images in which a measurement has to be the same before it is fixed, and how many in a row may miss it. */
        const val SETTLED = 5
        const val MISSED = 2
        /** Images in a row that have to disagree with a fixed edge before it is measured again. */
        const val WRONG = 6
        /** A less certain measurement than the fixed one does not replace it. */
        const val WORSE = 1.2
        const val SAME_LENGTH = .003
        const val SAME_LENGTH_PART = .015
        const val SAME_PLACE = .006
        /** The same, for each meter of distance from the camera. */
        const val SAME_PLACE_AWAY = .015
        /** The part that something in front leaves in view, relative to the length. */
        const val SAME_PART = .08
        const val OTHER_PART = 4
        /** Pixels, in an image with the usual size. */
        const val OFF = 4.0
        const val LINE_OFF = 2.5
        const val NEAR = 6.0
        const val REPEATED = 3.0
        /** Both sides of a joint or of a painted band, for example: one line is enough until they are measured. */
        const val TWIN = 9.0
        /** Images in a row that have to show a line beside its place, when the phone is held still. */
        const val BESIDE = 6
        /** Largest sine between two answers about the same line. */
        const val TURN = .06
        const val TRACK_TURN = .15
        const val SHARED = .5
        /** An end may be this far, in pixels or relative to the line, from where it was. */
        const val SAME_END = 10.0
        const val SAME_END_PART = .06
        /** The model often answers with only a part of a line, so growing needs less proof than shrinking. */
        const val LONGER = 4
        const val SHORTER = 12
        /** Images that have to show a line before it is drawn. */
        const val SEEN = 2
        const val SAME_DEPTH = .05
        /** Radians around its place where a fixed edge is looked for in the image. */
        const val FOUND = .008
        const val EDGE_GONE_MILLIS = 3_000L
        const val LINE_GONE_MILLIS = 4_000L
        /** A line at an unknown distance leaves its place when the camera moves this much, in meters. */
        const val MOVED = .03
        const val HELD_STILL = .004
        const val MOVED_GONE_MILLIS = 500L
    }

    private class Kept(var edge: EdgeMap.Edge) {
        var against = 0
        var otherPart = 0
        var goneSince: Long? = null
    }

    private class Settling(val edge: EdgeMap.Edge, val times: Int, val missed: Int = 0)

    /** A line without a length. It was last recognized from [eye], as the edge [source] of the map. */
    private class Held(val id: Int, var source: Int, var a: Point3d, var b: Point3d, var eye: Point3d) {
        var seen = 1
        var longer = 0
        var shorter = 0
        var beside = 0
        /** Where the camera was when the line was put in its place. */
        var laidFrom = eye
        var goneSince: Long? = null
    }

    private val kept = mutableListOf<Kept>()
    private var settling = emptyList<Settling>()
    private val held = mutableListOf<Held>()
    private var nextId = 1
    var edges: List<EdgeMap.Edge> = emptyList()
        private set
    var hints: List<EdgeMap.Hint> = emptyList()
        private set

    fun reset() {
        kept.clear()
        settling = emptyList()
        held.clear()
        edges = emptyList()
        hints = emptyList()
    }

    /** Takes what the map knows after the image of this [view]. */
    fun update(view: EdgeView, measured: List<EdgeMap.Edge>, recognized: List<EdgeMap.Hint>, now: Long) {
        val scale = max(view.width, view.height) / 640.0
        fix(view, measured, scale, now)
        val loose = measured.filter { edge -> kept.none { overlaps(it.edge, edge) } }
        // The ids of the edges and of the hints of the map are counted apart.
        hold(view, loose.map { EdgeMap.Hint(-it.id, it.seenA, it.seenB) } + recognized, scale, now)
        edges = kept.map { it.edge }
        hints = held.filter { it.seen >= SEEN }.map { EdgeMap.Hint(it.id, it.a, it.b) }
    }

    // Measured edges

    private fun fix(view: EdgeView, measured: List<EdgeMap.Edge>, scale: Double, now: Long) {
        val firm = measured.filter { it.firm }
        // The map may give an edge without one of its images; another length for it starts again.
        val waiting = settling.filter { before -> before.missed < MISSED && firm.none { overlaps(before.edge, it) } }
        settling = firm.map { edge -> Settling(edge, 1 + (settling.firstOrNull { agree(it.edge, edge) }?.times ?: 0)) } +
            waiting.map { Settling(it.edge, it.times, it.missed + 1) }
        kept.removeAll { fixed ->
            val latest = firm.filter { overlaps(fixed.edge, it) }.minByOrNull { apart(fixed.edge, it) }
            if (latest == null || agree(fixed.edge, latest) && !strays(view, fixed.edge, latest, scale) ||
                latest.error > fixed.edge.error * WORSE || fixed.edge.whole && !latest.whole) fixed.against = 0 else fixed.against++
            if (latest != null) showPart(fixed, latest)
            fixed.against >= WRONG
        }
        kept.removeAll { gone(it, view, measured, now) }
        for (ready in settling.filter { it.times >= SETTLED && it.missed == 0 }.sortedByDescending { it.edge.length })
            if (kept.size < MOST_EDGES && kept.none { overlaps(it.edge, ready.edge) }) kept += Kept(ready.edge.copy(id = nextId++))
    }

    /** What is in front of a fixed edge may change; the edge itself does not. */
    private fun showPart(fixed: Kept, now: EdgeMap.Edge) {
        val edge = fixed.edge
        val direction = unit(minus(edge.b, edge.a)) ?: return
        fun place(point: Point3d) = dot(minus(point, edge.a), direction).coerceIn(0.0, edge.length)
        val places = listOf(place(now.seenA), place(now.seenB)).sorted()
        val same = max(abs(places[0] - place(edge.seenA)), abs(places[1] - place(edge.seenB))) <= edge.length * SAME_PART
        fixed.otherPart = if (same || places[0] == places[1]) 0 else fixed.otherPart + 1
        if (fixed.otherPart < OTHER_PART) return
        fixed.otherPart = 0
        fixed.edge = edge.copy(seenA = plus(edge.a, times(direction, places[0])), seenB = plus(edge.a, times(direction, places[1])))
    }

    /** The edge should be in the image, but for a while it has not been there. */
    private fun gone(fixed: Kept, view: EdgeView, measured: List<EdgeMap.Edge>, now: Long): Boolean {
        val edge = fixed.edge
        val present = !inView(view, edge.seenA, edge.seenB) || measured.any { overlaps(edge, it) } ||
            view.edge(edge.seenA, edge.seenB)?.let { view.follow(it, FOUND) } != null
        if (present) { fixed.goneSince = null; return false }
        val since = fixed.goneSince ?: now.also { fixed.goneSince = it }
        return now - since >= EDGE_GONE_MILLIS
    }

    private fun agree(a: EdgeMap.Edge, b: EdgeMap.Edge) =
        abs(a.length - b.length) <= max(SAME_LENGTH, a.length * SAME_LENGTH_PART) && a.whole == b.whole &&
            apart(a, b) <= max(SAME_PLACE, a.away * SAME_PLACE_AWAY)

    /** Distance between the ends of both, whichever way each of them goes. */
    private fun apart(a: EdgeMap.Edge, b: EdgeMap.Edge) = min(
        max(MeshGeometry.distance(a.a, b.a), MeshGeometry.distance(a.b, b.b)),
        max(MeshGeometry.distance(a.a, b.b), MeshGeometry.distance(a.b, b.a)))

    /** Both are about the same part of the same line. */
    private fun overlaps(a: EdgeMap.Edge, b: EdgeMap.Edge): Boolean {
        val (long, short) = if (a.length >= b.length) a to b else b to a
        val direction = unit(minus(long.b, long.a)) ?: return false
        val other = unit(minus(short.b, short.a)) ?: return false
        if (abs(dot(direction, other)) < .99) return false
        val from = listOf(short.a, short.b).map { minus(it, long.a) }
        val reach = max(.004, min(long.away, short.away) * .01)
        if (from.any { norm(cross(it, direction)) > reach }) return false
        val places = from.map { dot(it, direction) }
        return min(long.length, places.max()) - max(0.0, places.min()) > short.length * .3
    }

    /** On the screen one of them is clearly beside the other. */
    private fun strays(view: EdgeView, a: EdgeMap.Edge, b: EdgeMap.Edge, scale: Double): Boolean {
        val first = view.edge(a.a, a.b) ?: return false
        val second = view.edge(b.a, b.b) ?: return false
        return max(abs(first.aside(second.ax, second.ay)), abs(first.aside(second.bx, second.by))) > OFF * scale
    }

    // Lines without a length

    private class Seen(val hint: EdgeMap.Hint, val line: ImageEdge)

    private fun hold(view: EdgeView, recognized: List<EdgeMap.Hint>, scale: Double, now: Long) {
        val seen = recognized.mapNotNull { hint -> view.edge(hint.a, hint.b)?.let { Seen(hint, it) } }
        val used = mutableSetOf<Seen>()
        held.removeAll { line ->
            val place = view.edge(line.a, line.b)
            val found = if (place == null) null else {
                val same = seen.filter { same(place, it.line, NEAR * scale) }
                used += same
                (seen.firstOrNull { it.hint.id == line.source && it !in used && abs(place.turn(it.line)) < TRACK_TURN }
                    ?: same.minByOrNull { away(place, it.line) })?.also { used += it }
            }
            if (found != null) {
                line.seen++
                line.goneSince = null
                line.eye = view.eye
                line.source = found.hint.id
                move(line, checkNotNull(place), found, view, scale)
                false
            } else line.seen < SEEN || lost(line, place, view, now)
        }
        val taken = held.mapNotNull { view.edge(it.a, it.b) }
        for (new in seen.filter { it !in used }.sortedByDescending { it.line.length })
            if (held.size < MOST_LINES && taken.none { same(it, new.line, TWIN * scale) }) held += Held(nextId++, new.hint.id, new.hint.a, new.hint.b, view.eye)
        clean(view, scale)
    }

    private fun lost(line: Held, place: ImageEdge?, view: EdgeView, now: Long): Boolean {
        val moved = MeshGeometry.distance(line.eye, view.eye) > MOVED
        if (!moved && (!inView(view, line.a, line.b) || place != null && view.follow(place, FOUND) != null)) {
            line.goneSince = null
            return false
        }
        val since = line.goneSince ?: now.also { line.goneSince = it }
        return now - since >= if (moved) MOVED_GONE_MILLIS else LINE_GONE_MILLIS
    }

    /** Leaves the line where it is on the screen, unless the edge is clearly beside it or its ends are others. */
    private fun move(line: Held, place: ImageEdge, found: Seen, view: EdgeView, scale: Double) {
        val now = if (place.along(found.line.bx, found.line.by) >= place.along(found.line.ax, found.line.ay)) found
            else Seen(EdgeMap.Hint(found.hint.id, found.hint.b, found.hint.a),
                ImageEdge(found.line.bx, found.line.by, found.line.ax, found.line.ay, 1.0))
        val from = place.along(now.line.ax, now.line.ay)
        val to = place.along(now.line.bx, now.line.by)
        val reach = max(SAME_END * scale, place.length * SAME_END_PART)
        line.longer = if (from < -reach || to > place.length + reach) line.longer + 1 else 0
        line.shorter = if (from > reach || to < place.length - reach) line.shorter + 1 else 0
        if (line.longer >= LONGER || line.shorter >= SHORTER) {
            val shrink = line.shorter >= SHORTER
            val grow = line.longer >= LONGER
            val first = if (from < 0 && grow || from > 0 && shrink) from else 0.0
            val last = if (to > place.length && grow || to < place.length && shrink) to else place.length
            line.longer = 0
            line.shorter = 0
            lay(line, place, first, last, now, view)
            return
        }
        // Compared where both of them are: beyond that a small turn looks like a large distance.
        val shared = listOf(max(0.0, from), min(place.length, to))
        val aside = shared.maxOf { along ->
            val x = place.ax + (place.bx - place.ax) * along / place.length
            val y = place.ay + (place.by - place.ay) * along / place.length
            abs(now.line.aside(x, y))
        }
        val before = MeshGeometry.distance(middle(line.a, line.b), view.eye)
        val after = MeshGeometry.distance(middle(now.hint.a, now.hint.b), view.eye)
        line.beside = if (aside > LINE_OFF * scale) line.beside + 1 else 0
        // While the phone moves the line has to follow its edge at once.
        val still = MeshGeometry.distance(line.laidFrom, view.eye) < HELD_STILL
        if (line.beside >= (if (still) BESIDE else 1) || abs(after - before) > before * SAME_DEPTH) lay(line, place, 0.0, place.length, now, view)
    }

    /** Puts the line on the edge that was found, between two places along where it was in the image. */
    private fun lay(line: Held, place: ImageEdge, from: Double, to: Double, found: Seen, view: EdgeView) {
        fun point(along: Double): Point3d? {
            val x = place.ax + (place.bx - place.ax) * along / place.length
            val y = place.ay + (place.by - place.ay) * along / place.length
            val on = found.line.along(x, y) / found.line.length
            val ray = view.toward(found.line.ax + (found.line.bx - found.line.ax) * on, found.line.ay + (found.line.by - found.line.ay) * on) ?: return null
            return nearest(found.hint.a, found.hint.b, view.eye, ray)
        }
        line.beside = 0
        line.laidFrom = view.eye
        val a = point(from)
        val b = point(to)
        line.a = if (a == null || b == null) found.hint.a else a
        line.b = if (a == null || b == null) found.hint.b else b
    }

    /** The place of the line through [a] and [b] that a camera ray points at, or null when it is behind the camera or almost never. */
    private fun nearest(a: Point3d, b: Point3d, eye: Point3d, ray: Point3d): Point3d? {
        val direction = unit(minus(b, a)) ?: return null
        val between = minus(eye, a)
        val along = dot(direction, ray)
        val apart = 1 - along * along
        if (apart < 1e-3) return null
        val place = (dot(between, direction) - dot(between, ray) * along) / apart
        return plus(a, times(direction, place)).takeIf { dot(minus(it, eye), ray) > .05 }
    }

    /** Two lines may end up on the same edge, and a fixed edge takes the place of the line that was there. */
    private fun clean(view: EdgeView, scale: Double) {
        val fixed = kept.mapNotNull { view.edge(it.edge.a, it.edge.b) }
        val drawn = mutableListOf<ImageEdge>()
        held.removeAll { line ->
            val place = view.edge(line.a, line.b) ?: return@removeAll false
            val measured = fixed.sumOf { if (beside(place, it, NEAR * scale)) shared(place, it) else 0.0 } >= place.length * SHARED
            val repeated = drawn.any { same(it, place, REPEATED * scale) }
            if (!measured && !repeated) drawn += place
            measured || repeated
        }
    }

    private fun same(a: ImageEdge, b: ImageEdge, reach: Double) = beside(a, b, reach) && shared(a, b) >= min(a.length, b.length) * SHARED

    private fun beside(a: ImageEdge, b: ImageEdge, reach: Double): Boolean {
        val (long, short) = if (a.length >= b.length) a to b else b to a
        return abs(long.turn(short)) < TURN && away(long, short) <= reach
    }

    private fun away(a: ImageEdge, b: ImageEdge): Double {
        val (long, short) = if (a.length >= b.length) a to b else b to a
        return max(abs(long.aside(short.ax, short.ay)), abs(long.aside(short.bx, short.by)))
    }

    private fun shared(a: ImageEdge, b: ImageEdge): Double {
        val from = a.along(b.ax, b.ay)
        val to = a.along(b.bx, b.by)
        return min(a.length, max(from, to)) - max(0.0, min(from, to))
    }

    private fun inView(view: EdgeView, a: Point3d, b: Point3d) =
        listOf(.25, .5, .75).all { view.place(plus(a, times(minus(b, a), it))) != null }

    private fun middle(a: Point3d, b: Point3d) = times(plus(a, b), .5)
}
