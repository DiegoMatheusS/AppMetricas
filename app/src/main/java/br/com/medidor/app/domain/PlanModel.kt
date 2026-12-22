package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.sqrt

/** What a surface of the model is made of. [CUT] is the top of the walls, as if the storey had been sliced there. */
internal enum class ModelMaterial { FLOOR, WALL, CUT, GLASS }

/**
 * A flat face, with its corners counterclockwise as seen from outside, and the [edges] that deserve a line.
 * Everything is in meters, with x to the right of the plan, y to its top and z up.
 */
internal class ModelSurface(
    val material: ModelMaterial, val corners: List<Point3d>, val edges: List<Pair<Point3d, Point3d>> = emptyList()
) {
    val normal: Point3d = normalOf(corners)
}

/** A stretch of wall, or everything that stands in an opening, from the bottom to the top. */
internal class ModelBlock(val shape: ConvexShape, val surfaces: List<ModelSurface>)

/** The floor of a room or of a doorway, with the shafts that go through it. */
internal class ModelGround(val outline: List<Point3d>, val holes: List<List<Point3d>> = emptyList())

/** One floor of the project. [blocks] never overlap, so they can be painted one after the other, over the [grounds]. */
internal class ModelStorey(val floorIndex: Int, val grounds: List<ModelGround>, val blocks: List<ModelBlock>) {
    val order = PaintOrder(blocks.map { it.shape })
}

/** The project in three dimensions, with its storeys from the lowest to the highest. */
internal class PlanModel(val storeys: List<ModelStorey>) {
    val isEmpty: Boolean get() = storeys.isEmpty()

    /** Every face as a convex polygon, for programs and screens that sort out by themselves what is in front. */
    fun surfaces(): List<ModelSurface> = storeys.flatMap { storey ->
        storey.grounds.flatMap { it.pieces() } + storey.blocks.flatMap { it.surfaces }
    }

    /** Only for a model that is not empty. */
    fun bounds() = ModelBounds(surfaces().flatMap { it.corners })

    companion object {
        /** Every floor with a scale and walls, or only the one being edited. */
        fun of(plan: ArchitectPlan, allFloors: Boolean): PlanModel {
            val chosen = if (allFloors) plan.floors.indices.toList() else listOf(plan.selectedFloor).filter { it in plan.floors.indices }
            return PlanModel(chosen.mapNotNull { index ->
                val below = if (allFloors) plan.floors.take(index).sumOf { it.wallHeightMeters.takeIf(::isLength) ?: 0.0 } else 0.0
                StoreyBuilder.of(plan.floors[index], below)?.build(index)
            })
        }

        /** The floor being edited exactly over its own printed sheet, with the storeys above it. */
        fun onSheet(plan: ArchitectPlan): PlanModel {
            val sheet = plan.floors.getOrNull(plan.selectedFloor) ?: return PlanModel(emptyList())
            return of(ArchitectPlan(plan.floors.drop(plan.selectedFloor).map { PlanFloorPose.relativeTo(sheet, it) }), allFloors = true)
        }

        /** Whether [of] would build anything, without building it. */
        fun exists(plan: ArchitectPlan): Boolean = plan.floors.any(StoreyBuilder::canBuild)

        /** Whether [onSheet] would build anything and there is an image of the sheet to look for. */
        fun hasSheet(plan: ArchitectPlan): Boolean {
            val floor = plan.floors.getOrNull(plan.selectedFloor) ?: return false
            return floor.calibrated && floor.imageFile != null && plan.floors.drop(plan.selectedFloor).any(StoreyBuilder::canBuild)
        }

        private fun isLength(value: Double) = value.isFinite() && value > 0
    }
}

private fun normalOf(corners: List<Point3d>): Point3d {
    var x = 0.0
    var y = 0.0
    var z = 0.0
    corners.indices.forEach {
        val a = corners[it]
        val b = corners[(it + 1) % corners.size]
        x += (a.y - b.y) * (a.z + b.z)
        y += (a.z - b.z) * (a.x + b.x)
        z += (a.x - b.x) * (a.y + b.y)
    }
    val length = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-12)
    return Point3d(x / length, y / length, z / length)
}

/** The floor in horizontal bands between its corners, because not every room is convex. */
private fun ModelGround.pieces(): List<ModelSurface> {
    val sides = (holes + listOf(outline)).flatMap { loop -> loop.indices.map { loop[it] to loop[(it + 1) % loop.size] } }
    val height = outline.first().z
    return sides.map { it.first.y }.distinct().sorted().zipWithNext().filter { (low, high) -> high - low > 1e-6 }.flatMap { (low, high) ->
        val middle = (low + high) / 2
        fun Pair<Point3d, Point3d>.at(y: Double) = first.x + (second.x - first.x) * (y - first.y) / (second.y - first.y)
        sides.filter { (a, b) -> (a.y > middle) != (b.y > middle) }.sortedBy { it.at(middle) }.chunked(2).filter { it.size == 2 }
            .map { (left, right) ->
                ModelSurface(ModelMaterial.FLOOR, listOf(left.at(low) to low, right.at(low) to low, right.at(high) to high, left.at(high) to high)
                    .distinct().map { (x, y) -> Point3d(x, y, height) })
            }.filter { it.corners.size > 2 }
    }
}

/** Raises the walls of a floor from [base], in the position the floor has over the others. */
private class StoreyBuilder private constructor(
    private val floor: PlanFloor, private val base: Double, private val footprint: WallFootprint, private val origin: PlanPixel
) {
    private val height = floor.wallHeightMeters
    /** A wall that ends at a door or window of another one leaves the opening free. */
    private val walls = footprint.openings.fold(footprint.pieces.disjoint()) { pieces, hole -> pieces.flatMap { it.without(hole.corners) } }
        .map { it.map(::place) }
    private val holes = footprint.openings.map { Hole(it.opening, it.corners.map(::place), PixelSegment(place(it.axis.start), place(it.axis.end))) }

    private inner class Hole(val opening: PlanOpening, val shape: ConvexShape, val axis: PixelSegment) {
        val bottom = opening.sillMeters
        val top = (opening.sillMeters + opening.heightMeters).coerceAtMost(height)
        fun touches(point: PlanPixel) = shape.any { it.distanceTo(point) < TOUCH }
    }

    /** From the image, where y goes down, to the model, where it goes up. Otherwise the project would come out mirrored. */
    private fun place(point: PlanPixel): PlanPixel {
        val local = point - origin
        val (x, y) = PlanFloorPose.rotate(local.x, local.y, floor.rotationDegrees.takeIf { it.isFinite() } ?: 0.0)
        return PlanPixel(x + (floor.offsetXMeters.takeIf { it.isFinite() } ?: 0.0),
            -(y + (floor.offsetYMeters.takeIf { it.isFinite() } ?: 0.0)))
    }

    private fun raise(point: PlanPixel, z: Double) = Point3d(point.x, point.y, base + z)

    fun build(index: Int): ModelStorey {
        val sides = walls.visibleSides()
        val grounds = PlanRooms.find(floor).all.map { room -> ModelGround(ground(room.outline), room.holes.map(::ground)) } +
            holes.filter { it.bottom < TOUCH }.map { hole -> ModelGround(hole.shape.map { raise(it, 0.0) }) }
        val fronts = (walls + holes.map { it.shape }).visibleSides().drop(walls.size)
        return ModelStorey(index, grounds, walls.mapIndexed { wall, shape -> ModelBlock(shape, solid(shape, sides[wall], sides.flatten())) } +
            holes.mapIndexed { hole, it -> ModelBlock(it.shape, inside(it, fronts[hole])) })
    }

    private fun ground(loop: List<PlanPoint>): List<Point3d> = loop.map { point ->
        val (x, y) = checkNotNull(FloorPlanMath.worldPointMeters(floor, point))
        raise(place(PlanPixel(x, y)), 0.0)
    }

    /** A wall from the floor to the top. Beside an opening it only shows between the sill and the lintel. */
    private fun solid(shape: ConvexShape, sides: List<PixelSegment>, all: List<PixelSegment>): List<ModelSurface> {
        val rim = mutableListOf<Pair<Point3d, Point3d>>()
        val faces = sides.map { side ->
            val outward = shape.outward(side)
            val jamb = holes.firstOrNull { it.touches(side.start) && it.touches(side.end) }
            val low = jamb?.bottom ?: 0.0
            val high = jamb?.top ?: height
            val ends = listOf(side.start, side.end).mapNotNull { end ->
                val hole = holes.firstOrNull { it.touches(end) }
                when {
                    hole != null -> raise(end, hole.bottom) to raise(end, hole.top)
                    goesOn(side, end, all) -> null
                    else -> raise(end, 0.0) to raise(end, height)
                }
            }
            if (jamb == null || high >= height - TOUCH) rim += raise(side.start, height) to raise(side.end, height)
            val across = listOfNotNull(low, high.takeIf { it < height - TOUCH }).map { raise(side.start, it) to raise(side.end, it) }
            side.wall(outward, low, high, ends + across)
        }
        return faces + flat(shape, height, ModelMaterial.CUT, rim) + flat(shape, 0.0, ModelMaterial.WALL, up = false)
    }

    /** Whether the same face continues in the next piece, where a line would only show how the wall was built. */
    private fun goesOn(side: PixelSegment, end: PlanPixel, all: List<PixelSegment>) = all.any { other ->
        other !== side && (other.start.distanceTo(end) < TOUCH || other.end.distanceTo(end) < TOUCH) &&
            side.vector.unit()?.let { direction -> other.vector.unit()?.let { abs(direction.cross(it)) < .01 } } == true
    }

    /** What stands in an opening: the wall below it, the glass of a window and the wall above it. */
    private fun inside(hole: Hole, fronts: List<PixelSegment>): List<ModelSurface> {
        fun lines(z: Double) = fronts.map { raise(it.start, z) to raise(it.end, z) }
        /** Both faces of the wall, with the line at [edge]. */
        fun faces(low: Double, high: Double, edge: Double) =
            fronts.zip(lines(edge)) { side, line -> side.wall(hole.shape.outward(side), low, high, listOf(line)) }
        val surfaces = mutableListOf<ModelSurface>()
        if (hole.bottom > TOUCH) {
            surfaces += faces(0.0, hole.bottom, edge = 0.0)
            surfaces += flat(hole.shape, hole.bottom, ModelMaterial.WALL, lines(hole.bottom))
        }
        if (hole.opening.type == OpeningType.WINDOW) surfaces += glass(hole)
        if (hole.top < height - TOUCH) {
            surfaces += flat(hole.shape, hole.top, ModelMaterial.WALL, up = false)
            surfaces += faces(hole.top, height, edge = hole.top)
            surfaces += flat(hole.shape, height, ModelMaterial.CUT, lines(height))
        }
        return surfaces
    }

    private fun glass(hole: Hole): ModelSurface {
        val (a, b) = hole.axis
        val corners = listOf(raise(a, hole.bottom), raise(b, hole.bottom), raise(b, hole.top), raise(a, hole.top))
        val middle = hole.axis.at(.5)
        return ModelSurface(ModelMaterial.GLASS, corners,
            corners.indices.map { corners[it] to corners[(it + 1) % corners.size] } + (raise(middle, hole.bottom) to raise(middle, hole.top)))
    }

    private fun PixelSegment.wall(outward: PlanPixel?, low: Double, high: Double, edges: List<Pair<Point3d, Point3d>>): ModelSurface {
        // Seen from outside, the corners go to the right along the bottom and come back along the top.
        val (left, right) = if (outward == null || vector.cross(outward) < 0) start to end else end to start
        return ModelSurface(ModelMaterial.WALL, listOf(raise(left, low), raise(right, low), raise(right, high), raise(left, high)), edges)
    }

    private fun flat(shape: ConvexShape, z: Double, material: ModelMaterial, edges: List<Pair<Point3d, Point3d>> = emptyList(),
                     up: Boolean = true): ModelSurface {
        val counterclockwise = shape.sides().sumOf { (a, b) -> a.cross(b) } > 0
        return ModelSurface(material, (if (counterclockwise == up) shape else shape.reversed()).map { raise(it, z) }, edges)
    }

    companion object {
        /** Closer than this, two points are the same corner. */
        private const val TOUCH = .002

        fun canBuild(floor: PlanFloor) = floor.calibrated && floor.walls.isNotEmpty() &&
            floor.wallHeightMeters.isFinite() && floor.wallHeightMeters > 0

        fun of(floor: PlanFloor, base: Double): StoreyBuilder? {
            val scale = FloorPlanMath.pixelsPerMeter(floor)?.takeIf { canBuild(floor) } ?: return null
            val footprint = WallFootprint(floor, scale)
            if (footprint.pieces.isEmpty()) return null
            return StoreyBuilder(floor, base, footprint, PlanPixel(floor.imageWidth / 2.0 / scale, floor.imageHeight / 2.0 / scale))
        }
    }
}
