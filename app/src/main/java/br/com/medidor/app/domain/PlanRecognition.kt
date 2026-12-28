package br.com.medidor.app.domain

/** What was read in a photo of [width] x [height] pixels. No [plan] means that no building was found in it. */
internal class PlanPhoto(val plan: PlanReading?, val width: Int, val height: Int, val coloured: Boolean,
                         val texts: List<PlanText> = emptyList(),
                         /** Two opposite corners of the stairs, when there are any. */
                         val stair: PixelSegment? = null)

/** Turns what was read in the photo of a floor into its walls, doors and windows. */
internal object PlanRecognition {
    private const val JOIN_METERS = .2
    private const val MAX_WALLS = 300
    private const val DOOR_HEIGHT = 2.1
    private const val WINDOW_SILL = .9
    private const val WINDOW_HEIGHT = 1.1

    /** The floor with everything that was found in place of what it had, or null when there is nothing to use. */
    fun apply(floor: PlanFloor, photo: PlanPhoto): PlanFloor? {
        val plan = photo.plan ?: return null
        fun point(pixel: PlanPixel) = PlanPoint((pixel.x / photo.width).coerceIn(0.0, 1.0).toFloat(),
            (pixel.y / photo.height).coerceIn(0.0, 1.0).toFloat())
        val found = plan.walls.take(MAX_WALLS).map { PlanWall(point(it.start), point(it.end)) }
        val scaled = scaled(floor.copy(walls = found, openings = emptyList(),
            // The one that a person marked in this same photo stays when no other is found.
            stair = photo.stair?.let { PlanStair(point(it.start), point(it.end)) } ?: floor.stair), PlanSize.pixelsPerMeter(plan) * floor.imageWidth / photo.width)
        var result = measured(scaled.copy(walls = joined(scaled)), plan.thickness * floor.imageWidth / photo.width, photo.texts)
        val pixelsPerMeter = FloorPlanMath.pixelsPerMeter(result) ?: return null
        for (opening in plan.openings.filter { it.wall < found.size }) {
            // The ends of the wall may have moved: the place in the plan is what counts.
            val original = floor.segment(found[opening.wall])
            val place = original.at((opening.start + opening.end) / 2 / plan.walls[opening.wall].vector.length)
            val door = opening.type == OpeningType.DOOR
            val wall = floor.segment(result.walls[opening.wall])
            val share = (opening.width * floor.imageWidth / photo.width / wall.vector.length).coerceAtMost(.98)
            val candidate = PlanOpening(opening.wall, opening.type, wall.fractionOf(place).coerceIn(share / 2, 1 - share / 2),
                share * wall.vector.length / pixelsPerMeter,
                if (door) 0.0 else WINDOW_SILL, if (door) DOOR_HEIGHT else WINDOW_HEIGHT,
                opening.swing.takeIf { door })
            if (FloorPlanMath.canAddOpening(result, candidate)) result = result.copy(openings = result.openings + candidate)
        }
        return WrittenOpenings.apply(result, photo.texts)
    }

    /** The sizes written on the plan are worth more than an estimate, and less than what the person said. */
    private fun measured(floor: PlanFloor, thickness: Double, texts: List<PlanText>): PlanFloor {
        if (!floor.scaleEstimated) return floor
        val scale = WrittenScale(floor, thickness).find(texts) ?: return floor
        val before = FloorPlanMath.pixelsPerMeter(floor) ?: return floor
        return floor.copy(knownMeters = floor.knownMeters * before / scale.pixelsPerMeter, scaleEstimated = false)
    }

    /** A measure that the person or the sheet gave is worth more than a guess. */
    private fun scaled(floor: PlanFloor, pixelsPerMeter: Double): PlanFloor {
        if (floor.calibrated && !floor.scaleEstimated) return floor
        val longest = floor.walls.maxBy { floor.segment(it).vector.length }
        return floor.copy(referenceStart = longest.start, referenceEnd = longest.end, scaleEstimated = true,
            knownMeters = floor.segment(longest).vector.length / pixelsPerMeter)
    }

    /**
     * The walls found in a photo stop a little before or after the one they should reach, up to about their
     * thickness. Each end goes to where the two lines meet, so that corners join and rooms close.
     */
    private fun joined(floor: PlanFloor): List<PlanWall> {
        val reach = (FloorPlanMath.pixelsPerMeter(floor) ?: return floor.walls) * JOIN_METERS
        val segments = floor.walls.map(floor::segment)
        return floor.walls.mapIndexed { index, wall ->
            val segment = segments[index]
            val line = segment.line ?: return@mapIndexed wall
            fun meeting(end: PlanPixel): PlanPoint? = segments.indices.filter { it != index }
                .mapNotNull { other ->
                    segments[other].line?.let(line::intersection)?.takeIf { segments[other].distanceTo(it) <= reach }
                }
                .minByOrNull { it.distanceTo(end) }?.takeIf { it.distanceTo(end) <= reach }?.let(floor::pointAt)
            PlanWall(meeting(segment.start) ?: wall.start, meeting(segment.end) ?: wall.end)
                .takeIf { floor.segment(it).vector.length > reach } ?: wall
        }
    }

    /** What was found, and where to correct it. [written]: the size came from what is written on the plan. */
    fun summary(floor: PlanFloor, coloured: Boolean = false, written: Boolean = false): String {
        val doors = floor.openings.count { it.type == OpeningType.DOOR }
        val windows = floor.openings.size - doors
        val parts = listOfNotNull(counted(floor.walls.size, "parede", "paredes"),
            counted(doors, "porta", "portas").takeIf { doors > 0 },
            counted(windows, "janela", "janelas").takeIf { windows > 0 })
        val found = if (parts.size < 2) parts.joinToString() else parts.dropLast(1).joinToString(", ") + " e " + parts.last()
        return "Encontrei $found. " + when {
            coloured -> "A planta é colorida e a leitura é feita para preto e branco: confira tudo."
            floor.scaleEstimated -> "O tamanho foi estimado: se souber uma medida, ajuste o tamanho."
            written -> "O tamanho veio das medidas da planta."
            else -> "Se algo ficou errado, corrija em Ajustar ou Portas."
        }
    }
}

internal fun counted(size: Int, one: String, many: String) = "$size ${if (size == 1) one else many}"
