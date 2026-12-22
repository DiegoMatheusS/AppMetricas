package br.com.medidor.app.domain

import kotlin.math.atan2
import kotlin.math.floor as roundDown

/** Name given by the person. It is kept at a point inside the room, because rooms are found from the walls. */
data class RoomName(val at: PlanPoint, val name: String)

/**
 * Area closed by walls. It is measured along the lines of the walls, exactly like the lengths shown on the plan:
 * a room of 4 m by 3 m has 12 m². [holes] are closed walls standing inside it, such as a shaft.
 */
data class PlanRoom(
    val outline: List<PlanPoint>,
    val holes: List<List<PlanPoint>>,
    val walls: Set<Int>,
    val areaM2: Double,
    val perimeterMeters: Double,
    val name: String? = null
) {
    fun contains(point: PlanPoint) = outline.surrounds(point) && holes.none { it.surrounds(point) }
}

/** [looseEnds] are ends of walls that touch nothing, the usual reason for a room that is not closed. */
data class PlanRooms(val all: List<PlanRoom> = emptyList(), val looseEnds: List<PlanPoint> = emptyList()) {
    val totalM2: Double get() = all.sumOf { it.areaM2 }

    /** Name for lists and drawings, where every room needs one. */
    fun title(index: Int): String = all[index].name ?: "Cômodo ${index + 1}"

    fun at(point: PlanPoint): PlanRoom? = all.firstOrNull { it.contains(point) }

    companion object {
        const val NAME_LIMIT = 40

        /** Long shapes narrower than this are the body of a wall drawn with two lines, not a room. */
        private const val MIN_WIDTH_METERS = .28

        /** Rows and columns tried when looking for the middle of a room. */
        private const val GRID = 24

        /** Rooms from top to bottom. Empty while the plan has no scale. */
        fun find(floor: PlanFloor): PlanRooms {
            val scale = FloorPlanMath.pixelsPerMeter(floor) ?: return PlanRooms()
            val graph = WallGraph(floor)
            val (inner, outer) = graph.loops().partition { it.area > 0 }
            // Walls closed on their own belong to the smallest room around them.
            val nested = outer.groupBy { island ->
                inner.filter { it.group != island.group && it.outline.surrounds(island.outline.first()) }.minByOrNull { it.area }
            }
            val rooms = inner.mapNotNull { loop ->
                val holes = nested[loop].orEmpty()
                val area = (loop.area + holes.sumOf { it.area }) / (scale * scale)
                val perimeter = (loop.length + holes.sumOf { it.length }) / scale
                if (area <= 0 || 2 * area / perimeter < MIN_WIDTH_METERS) return@mapNotNull null
                PlanRoom(loop.outline, holes.map { it.outline }, loop.walls + holes.flatMap { it.walls }, area, perimeter)
            }.sortedWith(compareBy({ room -> room.outline.minOf { it.y } }, { room -> room.outline.minOf { it.x } }))
            return PlanRooms(rooms.map { room ->
                room.copy(name = floor.roomNames.firstOrNull { room.contains(it.at) }?.name)
            }, graph.looseEnds)
        }

        /** Gives a room a name, numbered when another room already has it. A blank [text] removes the name. */
        fun rename(floor: PlanFloor, room: PlanRoom, text: String): PlanFloor {
            val others = floor.roomNames.filterNot { room.contains(it.at) }
            val name = text.trim().take(NAME_LIMIT)
            if (name.isEmpty()) return floor.copy(roomNames = others)
            val used = find(floor).all.filter { it.outline != room.outline }.mapNotNull { it.name?.lowercase() }.toSet()
            val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }
                .first { it.lowercase() !in used }
            return floor.copy(roomNames = others + RoomName(center(floor, room), free))
        }

        /** Walls that move can leave a name outside its room. The room is still the one closed by the same walls. */
        fun keepNames(before: PlanFloor, after: PlanFloor): PlanFloor {
            if (after.roomNames.isEmpty() || before.walls.size != after.walls.size || before.walls == after.walls) return after
            val old = find(before)
            val new = find(after)
            return after.copy(roomNames = after.roomNames.map { label ->
                val walls = old.at(label.at)?.walls ?: return@map label
                val room = new.all.filter { it.walls == walls }.singleOrNull()
                if (room == null || room.contains(label.at)) label else label.copy(at = center(after, room))
            })
        }

        /** A point well inside the room and close to its middle, where a label reads best. */
        fun center(floor: PlanFloor, room: PlanRoom): PlanPoint {
            val sides = room.sides(floor)
            val left = room.outline.minOf { it.x }
            val right = room.outline.maxOf { it.x }
            val top = room.outline.minOf { it.y }
            val bottom = room.outline.maxOf { it.y }
            val middle = PlanPoint((left + right) / 2, (top + bottom) / 2)
            val spots = (listOf(middle) + (1 until GRID).flatMap { row -> (1 until GRID).map { column ->
                PlanPoint(left + (right - left) * column / GRID, top + (bottom - top) * row / GRID)
            } }).filter(room::contains).associateWith { spot -> sides.minOf { it.distanceTo(floor.pixel(spot)) } }
            val clearance = spots.values.maxOrNull() ?: return besideAWall(floor, room, sides)
            return spots.filterValues { it >= clearance * .8 }.keys.minBy { floor.pixel(it).distanceTo(floor.pixel(middle)) }
        }

        /** Free width and height around a point of the room, in image pixels. */
        fun clearance(floor: PlanFloor, room: PlanRoom, point: PlanPoint): Pair<Double, Double> {
            val center = floor.pixel(point)
            val sides = room.sides(floor)
            // Twice the distance to the nearest wall on either side, along the line where across() does not change.
            fun span(across: (PlanPixel) -> Double, along: (PlanPixel) -> Double): Double {
                val walls = sides.filter { (a, b) -> (across(a) > across(center)) != (across(b) > across(center)) }.map { (a, b) ->
                    along(a) + (along(b) - along(a)) * (across(center) - across(a)) / (across(b) - across(a)) - along(center)
                }
                return 2 * minOf(walls.filter { it >= 0 }.minOrNull() ?: 0.0, -(walls.filter { it <= 0 }.maxOrNull() ?: 0.0))
            }
            return span({ it.y }, { it.x }) to span({ it.x }, { it.y })
        }

        /** For a room so thin and slanted that no point of the grid falls inside it. */
        private fun besideAWall(floor: PlanFloor, room: PlanRoom, sides: List<PixelSegment>): PlanPoint =
            sides.sortedByDescending { it.vector.length }.firstNotNullOfOrNull { side ->
                val inward = side.vector.unit()?.normal() ?: return@firstNotNullOfOrNull null
                listOf(1.0, -1.0).firstNotNullOfOrNull { floor.pointAt(side.at(.5) + inward * it)?.takeIf(room::contains) }
            } ?: room.outline.first()
    }
}

private fun PlanRoom.sides(floor: PlanFloor): List<PixelSegment> =
    (holes + listOf(outline)).flatMap { loop -> loop.map(floor::pixel).edges().map { (a, b) -> PixelSegment(a, b) } }

private fun <T> List<T>.edges(): List<Pair<T, T>> = indices.map { this[it] to this[(it + 1) % size] }

/** Even-odd rule. A wall that enters the room is passed on both sides and cancels itself. */
private fun List<PlanPoint>.surrounds(point: PlanPoint): Boolean = edges().count { (a, b) ->
    (a.y > point.y) != (b.y > point.y) &&
        point.x < (b.x - a.x).toDouble() * (point.y - a.y) / (b.y - a.y) + a.x
} % 2 == 1

/** Walls as a network: corners, meetings and crossings joined by stretches of wall. */
private class WallGraph(private val floor: PlanFloor) {
    /** One side of the network. [area] is in square pixels, negative when it is seen from outside. */
    class Loop(val outline: List<PlanPoint>, val walls: Set<Int>, val area: Double, val length: Double, val group: Int)

    private companion object { const val INVISIBLE_GAP_METERS = .05 }

    private val reach = floor.joinReach
    private val nodes = mutableListOf<PlanPixel>()
    private val cells = mutableMapOf<Pair<Int, Int>, MutableList<Int>>()
    private val links = mutableListOf<MutableMap<Int, Int>>()

    val looseEnds: List<PlanPoint>

    init {
        val walls = floor.walls.map(floor::segment)
        val segments = walls.withIndex() + gaps(walls)
        segments.forEach { (_, segment) -> addNode(segment.start); addNode(segment.end) }
        walls.forEachIndexed { index, a ->
            for (other in index + 1 until walls.size) crossing(a, walls[other])?.let(::addNode)
        }
        segments.forEach { (wall, segment) ->
            nodes.indices.filter { segment.distanceTo(nodes[it]) <= reach }.sortedBy { segment.fractionOf(nodes[it]) }
                .zipWithNext { a, b ->
                    links[a].putIfAbsent(b, wall)
                    links[b].putIfAbsent(a, wall)
                }
        }
        looseEnds = nodes.indices.filter { links[it].size == 1 }.map(::point)
        trimLooseWalls()
    }

    /** Short pieces that complete walls ending so close to another that nobody would see the gap. */
    private fun gaps(walls: List<PixelSegment>): List<IndexedValue<PixelSegment>> {
        val limit = (FloorPlanMath.pixelsPerMeter(floor) ?: return emptyList()) * INVISIBLE_GAP_METERS
        return walls.flatMapIndexed { index, wall ->
            listOf(wall.start, wall.end).mapNotNull { end ->
                walls.filterIndexed { other, _ -> other != index }.map { it.nearestTo(end) }
                    .filter { it.distanceTo(end) > reach && it.distanceTo(end) <= limit }
                    .minByOrNull { it.distanceTo(end) }?.let { IndexedValue(index, PixelSegment(end, it)) }
            }
        }
    }

    /** Points closer than the join reach are the same corner. */
    private fun addNode(pixel: PlanPixel) {
        val column = roundDown(pixel.x / reach).toInt()
        val row = roundDown(pixel.y / reach).toInt()
        for (x in column - 1..column + 1) for (y in row - 1..row + 1)
            if (cells[x to y].orEmpty().any { nodes[it].distanceTo(pixel) <= reach }) return
        cells.getOrPut(column to row) { mutableListOf() } += nodes.size
        nodes += pixel
        links += mutableMapOf<Int, Int>()
    }

    private fun crossing(a: PixelSegment, b: PixelSegment): PlanPixel? {
        val cross = a.vector.cross(b.vector)
        if (cross == 0.0) return null
        val along = (b.start - a.start).cross(b.vector) / cross
        val other = (b.start - a.start).cross(a.vector) / cross
        return if (along in 0.0..1.0 && other in 0.0..1.0) a.at(along) else null
    }

    /** A wall that leads nowhere does not close anything. */
    private fun trimLooseWalls() {
        val queue = ArrayDeque(nodes.indices.filter { links[it].size == 1 })
        while (queue.isNotEmpty()) {
            val end = queue.removeFirst()
            val next = links[end].keys.singleOrNull() ?: continue
            links[end].clear()
            links[next].remove(end)
            if (links[next].size == 1) queue += next
        }
    }

    /** Follows every wall on both sides, always turning to the same hand. */
    fun loops(): List<Loop> {
        val around = nodes.indices.map { node -> links[node].keys.sortedBy {
            (nodes[it] - nodes[node]).let { direction -> atan2(direction.y, direction.x) }
        } }
        val groups = groups()
        val seen = mutableSetOf<Pair<Int, Int>>()
        val result = mutableListOf<Loop>()
        for (start in nodes.indices) for (first in around[start]) {
            if ((start to first) in seen) continue
            val path = mutableListOf<Int>()
            var from = start
            var to = first
            while (seen.add(from to to)) {
                path += from
                val options = around[to]
                val next = options[(options.indexOf(from) - 1 + options.size) % options.size]
                from = to
                to = next
            }
            val sides = path.edges()
            result += Loop(path.map(::point), sides.mapNotNull { (a, b) -> links[a][b] }.toSet(),
                sides.sumOf { (a, b) -> nodes[a].cross(nodes[b]) } / 2,
                sides.sumOf { (a, b) -> nodes[a].distanceTo(nodes[b]) }, groups[start])
        }
        return result
    }

    /** Walls that are connected to each other have the same number. */
    private fun groups(): IntArray {
        val result = IntArray(nodes.size) { -1 }
        for (first in nodes.indices) {
            if (result[first] >= 0) continue
            val queue = ArrayDeque(listOf(first))
            result[first] = first
            while (queue.isNotEmpty()) links[queue.removeFirst()].keys.filter { result[it] < 0 }.forEach {
                result[it] = first
                queue += it
            }
        }
        return result
    }

    private fun point(node: Int): PlanPoint = floor.pointAt(nodes[node])
        ?: PlanPoint((nodes[node].x / floor.imageWidth).toFloat().coerceIn(0f, 1f),
            (nodes[node].y / floor.imageHeight).toFloat().coerceIn(0f, 1f))
}
