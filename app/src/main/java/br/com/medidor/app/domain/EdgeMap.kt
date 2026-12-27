package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Straight edges of the place around the camera, with their real length. The edges of each image
 * are recognized again in the next ones, and the movement of the camera tells how far each one is.
 * They stay in the place where they are, so they go on being drawn while the camera moves and
 * close the shape of the objects little by little. Used from a single thread.
 */
internal class EdgeMap {
    private companion object {
        const val MOST_SIGHTS = 24
        const val MOST_ENDS = 24
        const val MOST_TRACKS = 160
        /** Camera places closer than this repeat the same view. */
        const val SAME_PLACE = .004
        /** Largest angle, in radians, between an edge and where it was expected. */
        const val EXPECTED = .006
        const val SEARCH = .035
        /** The same for an edge that is recognized by what it looks like. */
        const val WIDE_SEARCH = .08
        const val FOUND = .008
        /** Two edges this alike cannot be told apart while the distance is still unknown. */
        const val AMBIGUOUS = .004
        /** Largest change of the brightness beside an edge between two images, of 255. */
        const val SAME_SIDE = 40.0
        const val CLEAR_STEP = 15.0
        /** Of the last images with the edge in view, how many have to show it. */
        const val RECENT = 8
        const val MIN_SEEN = .5
        /** How far from where it is seen an edge may be drawn, in usual errors of one view. */
        const val STRAY = 3.5
        /** Relative uncertainty of the distance from which there is a measurement. */
        const val GOOD_ERROR = .05
        const val FIRM_ERROR = .025
        /** An edge that lies on a recognized surface takes its place from it, which is steadier. */
        const val ON_SURFACE_ERROR = .01
        const val MIN_HITS = 4
        /** Places of an edge that are tried to know which part of it is in the image. */
        const val PARTS = 16
        const val SHORTEST = .008
        const val FORGET_MILLIS = 1_200L
        /** Images in a row, with the edge in view, without seeing it. */
        const val GONE = 10
    }

    /** A plane recognized by the phone; [covers] tells whether a point of it was really seen. */
    class Surface(val plane: SurfacePlane, val covers: (Point3d) -> Boolean)

    /** What is measured: an edge from [a] to [b]. [error] is the relative uncertainty of its length. */
    data class Edge(
        val id: Int, val a: Point3d, val b: Point3d, val error: Double,
        /** The edge goes on beyond what was seen, or behind something, so it is at least this long. */
        val openA: Boolean, val openB: Boolean, val firm: Boolean,
        /** The part of it that nothing hides from the camera now. */
        val seenA: Point3d = a, val seenB: Point3d = b,
        /** How far from the camera it was when it was measured. */
        val away: Double = 0.0
    ) {
        val length get() = MeshGeometry.distance(a, b)
        val whole get() = !openA && !openB
        val middle get() = Point3d((a.x + b.x) / 2, (a.y + b.y) / 2, (a.z + b.z) / 2)
    }

    /** Edge that was recognized but not measured yet; its distance is only a guess, good enough to draw it. */
    data class Hint(val id: Int, val a: Point3d, val b: Point3d)

    /** Where an edge ended in one view. [tee]: on the middle of another edge, which may only be hiding the rest of it. */
    private class EndSample(val eye: Point3d, val ray: Point3d, val open: Boolean, val corner: Boolean, val tee: Boolean)

    private class End(val place: Double, val open: Boolean, val tee: Boolean)

    private inner class Track(val id: Int, first: EdgeSight, now: Long) {
        val sights = mutableListOf(first)
        var latest = first
        /** The newest view tells the place of the edge, but not its ends. */
        var followed = false
        var hits = 1
        var misses = 0
        var seenAt = now
        /** Whether each of the last images that should show the edge did. */
        val recent = ArrayDeque(listOf(true))
        val present get() = misses < 2 && recent.count { it } >= recent.size * MIN_SEEN
        /** Points of the line at the ends of the newest view, once their distance is known. */
        var line: Line? = null
        /** Rough distance, used to know where to look for the edge in the next image. */
        var guess: Double? = null
        /** The same, while there is only what is beside it. */
        var nearby: Double? = null
        /** Where it starts and ends, along the [line]. */
        var from = 0.0
        var to = 0.0
        var openA = false
        var openB = false
        var teeA = false
        var teeB = false
        val firstEnds = ArrayDeque<EndSample>()
        val lastEnds = ArrayDeque<EndSample>()

        fun add(sight: EdgeSight, now: Long) {
            latest = sight
            followed = false
            hits++
            misses = 0
            seenAt = now
            remember(true)
            val near = sights.indexOfFirst { MeshGeometry.distance(it.eye, sight.eye) < SAME_PLACE }
            if (near >= 0) sights.removeAt(near)
            sights += sight
            if (sights.size > MOST_SIGHTS) {
                // The view closest to its neighbours adds the least.
                val extra = (0 until sights.size - 1).minBy { index ->
                    sights.indices.filter { it != index }.minOf { MeshGeometry.distance(sights[it].eye, sights[index].eye) }
                }
                sights.removeAt(extra)
            }
        }

        /** Seen where it was expected; its ends are known only as far as they were before. */
        fun follow(sight: EdgeSight, now: Long) {
            val before = hits
            add(sight, now)
            followed = true
            hits = before
        }

        fun miss() {
            misses++
            remember(false)
        }

        /** What was measured is not where the newest image shows the edge, so one of the two is wrong. */
        fun strays(): Boolean {
            val place = line ?: return false
            return listOf(from, to).map(place::at).plus(listOf(latest.a, latest.b).mapNotNull { place.place(latest.eye, it) }.map(place::at)).any {
                abs(dot(latest.normal, unit(minus(it, latest.eye)) ?: return true)) > STRAY * latest.noise
            }
        }

        fun doubt() {
            recent.removeLast()
            remember(false)
        }

        private fun remember(seen: Boolean) {
            recent += seen
            if (recent.size > RECENT) recent.removeFirst()
        }
    }

    /** Infinite line through [point]; [error] is the relative uncertainty of the distance. */
    private class Line(val point: Point3d, val direction: Point3d, val error: Double, val length: Double) {
        fun at(place: Double) = plus(point, times(direction, place))
        fun aside(p: Point3d) = norm(cross(minus(p, point), direction))
        /** Place on the line that is closest to a camera ray. */
        fun place(eye: Point3d, ray: Point3d): Double? {
            val between = minus(eye, point)
            val along = dot(direction, ray)
            val apart = 1 - along * along
            if (apart < 1e-4) return null
            return (dot(between, direction) - dot(between, ray) * along) / apart
        }
    }

    private val tracks = mutableListOf<Track>()
    private var nextId = 1
    var edges: List<Edge> = emptyList()
        private set
    var hints: List<Hint> = emptyList()
        private set

    fun reset() {
        tracks.clear()
        edges = emptyList()
        hints = emptyList()
    }

    /**
     * [proposals]: what the model answered for the image of this [view]. [points] of the scene whose
     * place is already known give a first idea of how far the edges beside them are.
     */
    fun observe(view: EdgeView, proposals: List<ImageEdge>, surfaces: List<Surface>, points: List<Point3d>, now: Long) {
        val sights = view.sights(proposals)
        val usual = usualDistance()
        val expected = tracks.map { corrected(expectation(it, view.eye, usual), view) }
        val found = match(expected, sights)
        for ((index, track) in tracks.withIndex()) {
            val place = expected[index]
            val sight = found[index]?.let { if (dot(it.normal, place.normal) >= 0) it else it.reversed() }
            if (sight != null) track.add(sight, now)
            else {
                // The model overlooks an edge now and then; the image itself tells whether it is there.
                val followed = if (place.found) place.edge?.let { view.follow(it, place.reach) }
                    ?.let { if (dot(it.normal, place.normal) >= 0) it else it.reversed() }?.takeIf { alike(track.latest, it) } else null
                if (followed != null) track.follow(followed, now)
                else if (track.line == null || inView(place, view)) track.miss()
            }
        }
        tracks.removeAll { if (it.line == null) now - it.seenAt > FORGET_MILLIS || it.misses > 4 else it.misses >= GONE }
        val used = found.filterNotNull().toSet()
        val known = KnownPlaces(view, points)
        for (track in tracks) if (track.line == null && track.latest.eye == view.eye) track.nearby = known.beside(track.latest) ?: track.nearby
        for (sight in sights) if (sight !in used && tracks.size < MOST_TRACKS)
            tracks += Track(nextId++, sight, now).apply { nearby = known.beside(sight) }
        for (track in tracks) if (track.seenAt == now) {
            locate(track, surfaces)
            if (track.strays()) track.doubt()
        }
        unite()
        publish(view)
    }

    /** For each expected edge, the seen one that fits it best; each one is used only once. */
    private fun match(expected: List<Expectation>, sights: List<EdgeSight>): List<EdgeSight?> {
        class Pair(val track: Int, val sight: Int, val cost: Double)
        val pairs = mutableListOf<Pair>()
        for ((t, place) in expected.withIndex()) {
            val options = sights.indices.mapNotNull { s -> difference(place, sights[s])?.let { Pair(t, s, it) } }.sortedBy { it.cost }
            if (options.isEmpty()) continue
            val unsure = tracks[t].line == null && !place.found && place.reach > EXPECTED * 2 && options.size > 1 &&
                options[1].cost - options[0].cost < AMBIGUOUS
            if (!unsure) pairs += options
        }
        val result = arrayOfNulls<EdgeSight>(expected.size)
        val taken = BooleanArray(sights.size)
        for (pair in pairs.sortedBy { it.cost }) {
            if (result[pair.track] != null || taken[pair.sight]) continue
            result[pair.track] = sights[pair.sight]
            taken[pair.sight] = true
        }
        return result.asList()
    }

    /** Both have the same light and dark sides; the background of one of them may have changed. */
    private fun alike(a: EdgeSight, b: EdgeSight): Boolean {
        val stepA = a.left - a.right
        val stepB = b.left - b.right
        if (abs(stepA) > CLEAR_STEP && abs(stepB) > CLEAR_STEP && stepA * stepB < 0) return false
        return min(abs(a.left - b.left), abs(a.right - b.right)) < SAME_SIDE
    }

    private fun usualDistance(): Double {
        val known = tracks.mapNotNull { it.guess }.sorted()
        return if (known.isEmpty()) 1.0 else known[known.size / 2]
    }

    /** [from] and [to] are in the world; [a] and [b] are their directions. */
    private data class Expectation(val from: Point3d, val to: Point3d, val a: Point3d, val b: Point3d, val normal: Point3d,
        val reach: Double, val last: EdgeSight,
        /** Where the part seen in the last image is now, and how far to look for something like it. */
        val seenFrom: Point3d, val seenTo: Point3d, val wide: Double,
        /** Its place in the image; [found] when it was recognized there, not only calculated. */
        val edge: ImageEdge? = null, val found: Boolean = false)

    /** The same expectation, moved to where the image shows something that looks like the edge. */
    private fun corrected(expected: Expectation, view: EdgeView): Expectation {
        val edge = view.edge(expected.from, expected.to)
        // Only the part of it that was seen last looks like that.
        val seen = edge?.let { view.edge(expected.seenFrom, expected.seenTo) }
        val shift = seen?.let { expected.last.look?.let { look -> view.find(look, seen, expected.wide) } } ?: return expected.copy(edge = edge)
        fun moved(x: Double, y: Double): Pair<Double, Double> {
            val aside = shift.at((seen.along(x, y) / seen.length).coerceIn(-.5, 1.5))
            return x + (seen.by - seen.ay) / seen.length * aside to y - (seen.bx - seen.ax) / seen.length * aside
        }
        val (ax, ay) = moved(edge.ax, edge.ay)
        val (bx, by) = moved(edge.bx, edge.by)
        val a = view.toward(ax, ay)
        val b = view.toward(bx, by)
        val normal = if (a == null || b == null) null else unit(cross(a, b))
        return if (a == null || b == null || normal == null) expected
            else expected.copy(a = a, b = b, normal = normal, reach = FOUND, edge = ImageEdge(ax, ay, bx, by, 1.0), found = true)
    }

    /** Where an edge should appear for a camera at [eye]. */
    private fun expectation(track: Track, eye: Point3d, usual: Double): Expectation {
        val line = track.line
        val seen = track.latest
        val distance = track.guess ?: track.nearby ?: usual
        val from = line?.at(track.from) ?: plus(seen.eye, times(seen.a, distance))
        val to = line?.at(track.to) ?: plus(seen.eye, times(seen.b, distance))
        val a = unit(minus(from, eye)) ?: seen.a
        val b = unit(minus(to, eye)) ?: seen.b
        val moved = MeshGeometry.distance(eye, seen.eye) / distance
        val doubt = moved * (if (line != null) line.error * 2 else if (track.guess != null) .25 else if (track.nearby != null) .3 else .6)
        fun now(ray: Point3d) = line?.place(seen.eye, ray)?.let(line::at) ?: plus(seen.eye, times(ray, distance))
        return Expectation(from, to, a, b, unit(cross(a, b)) ?: seen.normal, min(SEARCH, EXPECTED + doubt), seen,
            now(seen.a), now(seen.b), min(WIDE_SEARCH, EXPECTED * 2 + doubt))
    }

    /** How far the seen edge is from the expected one, or null when it is another edge. */
    private fun difference(expected: Expectation, sight: EdgeSight): Double? {
        val facing = dot(expected.normal, sight.normal)
        if (abs(facing) < .985) return null
        val expectedWidth = angle(expected.a, expected.b)
        // The shorter one is compared with the line of the longer one.
        val aside = if (sight.width <= expectedWidth) max(abs(dot(expected.normal, sight.a)), abs(dot(expected.normal, sight.b)))
            else max(abs(dot(sight.normal, expected.a)), abs(dot(sight.normal, expected.b)))
        if (aside > expected.reach) return null
        val places = listOf(sight.along(expected.a), sight.along(expected.b))
        val shared = (min(1.0, places.max()) - max(0.0, places.min())) * sight.width
        val part = shared / min(sight.width, expectedWidth)
        if (part < .35 || !alike(expected.last, if (facing >= 0) sight else sight.reversed())) return null
        return aside + .01 * (1 - part.coerceAtMost(1.0))
    }

    private fun inView(expected: Expectation, view: EdgeView): Boolean =
        listOf(.25, .5, .75).all { view.place(plus(expected.from, times(minus(expected.to, expected.from), it))) != null }

    /** Two of them may start on different parts of one edge; they become one when they meet. */
    private fun unite() {
        val measured = tracks.filter { it.line != null }.sortedByDescending { it.hits }
        val gone = mutableSetOf<Track>()
        for ((index, track) in measured.withIndex()) {
            if (track in gone) continue
            val line = checkNotNull(track.line)
            for (other in measured.drop(index + 1)) {
                if (other in gone) continue
                val second = checkNotNull(other.line)
                if (abs(dot(line.direction, second.direction)) < .995) continue
                val away = MeshGeometry.distance(track.latest.eye, second.point)
                val ends = listOf(second.at(other.from), second.at(other.to))
                val near = max(.003, away * .008)
                if (ends.any { line.aside(it) > near }) continue
                val places = ends.map { dot(minus(it, line.point), line.direction) }
                if (places.min() > track.to + near || places.max() < track.from - near) continue
                track.from = min(track.from, places.min())
                track.to = max(track.to, places.max())
                gone += other
            }
        }
        tracks.removeAll(gone)
    }

    private fun locate(track: Track, surfaces: List<Surface>) {
        val fix = EdgeParallax.locate(track.sights) ?: return
        val newest = track.sights.last()
        if (fix.a.relative < .3 && fix.b.relative < .3) track.guess = (fix.a.distance + fix.b.distance) / 2
        val error = max(fix.a.relative, fix.b.relative)
        val found = surfaces.mapNotNull { onSurface(newest, fix, it) }.minByOrNull { it.error }
            ?: if (error > GOOD_ERROR) return else line(plus(newest.eye, times(newest.a, fix.a.distance)),
                plus(newest.eye, times(newest.b, fix.b.distance)), error) ?: return
        val old = track.line
        track.line = found
        if (old == null) for (sight in track.sights.dropLast(1)) addEnds(track, found, sight)
        else {
            track.from = dot(minus(old.at(track.from), found.point), found.direction)
            track.to = dot(minus(old.at(track.to), found.point), found.direction)
        }
        if (!track.followed) addEnds(track, found, newest)
        end(track.firstEnds, found, -1.0)?.let { track.from = it.place; track.openA = it.open; track.teeA = it.tee }
        end(track.lastEnds, found, 1.0)?.let { track.to = it.place; track.openB = it.open; track.teeB = it.tee }
    }

    private fun addEnds(track: Track, line: Line, sight: EdgeSight) {
        val first = line.place(sight.eye, sight.a) ?: return
        val last = line.place(sight.eye, sight.b) ?: return
        if (last <= first) return
        track.firstEnds += EndSample(sight.eye, sight.a, sight.openA, sight.cornerA, sight.cornerA && !sight.tipA)
        track.lastEnds += EndSample(sight.eye, sight.b, sight.openB, sight.cornerB, sight.cornerB && !sight.tipB)
        if (track.firstEnds.size > MOST_ENDS) track.firstEnds.removeFirst()
        if (track.lastEnds.size > MOST_ENDS) track.lastEnds.removeFirst()
    }

    private fun line(a: Point3d, b: Point3d, error: Double): Line? {
        val length = MeshGeometry.distance(a, b)
        return unit(minus(b, a))?.takeIf { length > .004 }?.let { Line(a, it, error, length) }
    }

    /** The edge laid on a recognized surface, when its own movement agrees with that. */
    private fun onSurface(sight: EdgeSight, fix: EdgeParallax.Fix, surface: Surface): Line? {
        val a = surface.plane.intersect(sight.eye, sight.a) ?: return null
        val b = surface.plane.intersect(sight.eye, sight.b) ?: return null
        val ends = listOf(a to fix.a, b to fix.b)
        val differences = ends.map { (point, end) ->
            val near = 1 / MeshGeometry.distance(point, sight.eye)
            val difference = abs(near - end.near) / end.near
            if (end.relative > .05 || difference > 2 * end.relative + .008) return null
            difference
        }
        if (differences.max() > .04 || !surface.covers(Point3d((a.x + b.x) / 2, (a.y + b.y) / 2, (a.z + b.z) / 2))) return null
        return line(a, b, max(ON_SURFACE_ERROR, differences.average()))
    }

    private fun publish(view: EdgeView) {
        val pieces = tracks.mapNotNull { track ->
            val line = track.line ?: return@mapNotNull null
            if (track.hits < MIN_HITS || !track.present || track.to - track.from < SHORTEST) return@mapNotNull null
            val seen = visible(track, line, view) ?: return@mapNotNull null
            EdgeShape.Piece(track.id, line.point, line.direction, track.from, track.to, track.openA, track.openB,
                track.teeA, track.teeB, seen.start, seen.endInclusive, line.error,
                track.hits >= 8 && line.error <= FIRM_ERROR, MeshGeometry.distance(track.latest.eye, line.at((track.from + track.to) / 2)))
        }
        edges = EdgeShape.close(pieces).filter { it.length >= SHORTEST }
        hints = tracks.filter { it.line == null && it.hits >= 2 && it.misses == 0 }.map {
            val distance = it.guess ?: it.nearby ?: usualDistance()
            Hint(it.id, plus(it.latest.eye, times(it.latest.a, distance)), plus(it.latest.eye, times(it.latest.b, distance)))
        }
    }

    /** The part of the edge, along its line, that nothing hides from the camera now. */
    private fun visible(track: Track, line: Line, view: EdgeView): ClosedFloatingPointRange<Double>? {
        val look = track.latest.look ?: return null
        val size = track.to - track.from
        // Seen from the image, so an end behind the camera or far outside does not count.
        val parts = (0..PARTS).filter { view.place(line.at(track.from + size * it / PARTS)) != null }
        if (parts.size < 2) return null
        val from = track.from + size * parts.first() / PARTS
        val to = track.from + size * parts.last() / PARTS
        val edge = view.edge(line.at(from), line.at(to)) ?: return null
        val seen = view.visible(look, edge) ?: return null
        // Halfway in the image is not halfway on the edge.
        fun place(part: Double) = view.toward(edge.ax + (edge.bx - edge.ax) * part, edge.ay + (edge.by - edge.ay) * part)
            ?.let { line.place(view.eye, it) }
        val first = if (seen.start < .03) from else place(seen.start) ?: return null
        val last = if (seen.endInclusive > .97) to else place(seen.endInclusive) ?: return null
        return if (last > first) first..last else null
    }

    /**
     * The end of an edge is where most of the views put it. A view in which the edge leaves the
     * image, or is partly hidden, only tells that it is at least that long.
     */
    private fun end(samples: List<EndSample>, line: Line, outwards: Double): End? {
        // Each new view places the line better, and with it all the ends that were seen before.
        val places = samples.mapNotNull { sample -> line.place(sample.eye, sample.ray)?.let { sample to it * outwards } }
        if (places.isEmpty()) return null
        val closed = places.filter { !it.first.open }.map { it.second }.sorted()
        val farthest = places.filter { it.first.open }.maxOfOrNull { it.second }
        if (closed.isEmpty()) return End(checkNotNull(farthest) * outwards, open = true, tee = false)
        val corners = places.filter { !it.first.open && it.first.corner }.map { it.second }.sorted()
        val chosen = if (corners.size * 3 >= closed.size) corners else closed
        val place = chosen[(chosen.size * .6).toInt().coerceAtMost(chosen.lastIndex)]
        if (farthest != null && farthest > place + .02 && closed.size < 4) return End(farthest * outwards, open = true, tee = false)
        return End(place * outwards, open = false, tee = places.count { it.first.tee } * 2 > closed.size)
    }
}
