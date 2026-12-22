package br.com.medidor.app.domain

enum class RoomAction(val label: String) {
    CORNER("Marcar canto"), CEILING("Marcar teto"), CLOSE("Fechar cômodo"), OPENING("Marcar")
}

/** What was marked so far, in world coordinates. [openingStart]: wall and first corner of an opening still being marked. */
internal class RoomDraft(
    val corners: List<RoomPoint>, val height: Double?, val closed: Boolean,
    openings: List<RoomOpening> = emptyList(), val openingStart: Pair<Int, WallPoint>? = null
) {
    /** The finished room; the corners may have been corrected since the openings were marked. */
    val room: RoomShape? = height?.takeIf { closed }?.let { high ->
        runCatching {
            val walls = RoomShape(corners, high)
            walls.copy(openings = openings.map { it.within(walls.wallLengths[it.wall], high) })
        }.getOrNull()
    }
}

/**
 * Result of the aim in one camera frame: what the button does now and what the person should do.
 * [target] is null when there is nothing to mark; [opening] is the door or window as it would be marked.
 */
internal class RoomStep(
    val action: RoomAction, val message: String, val target: Point3d? = null, val valid: Boolean = false,
    val wall: Int? = null, val opening: RoomOpening? = null
)

/** Leads the person through the room: first corner, ceiling, other corners, and then doors and windows. */
internal object RoomGuide {
    private const val NEXT_CORNER = "Mire no próximo canto do chão. Se um móvel tapar, mire no canto do teto."

    fun step(ray: AimRay, draft: RoomDraft, floorY: Double): RoomStep = when {
        draft.room != null -> opening(ray, draft, draft.room, floorY)
        draft.corners.isNotEmpty() && draft.height == null -> ceiling(ray, draft.corners.first(), floorY)
        else -> corner(ray, draft, floorY)
    }

    /** Where a [position] of the wall is, measured along the wall and up from the floor. */
    fun onWall(wall: Pair<RoomPoint, RoomPoint>, position: Point3d, floorY: Double): WallPoint {
        val (a, b) = wall
        val along = ((position.x - a.x) * (b.x - a.x) + (position.z - a.z) * (b.z - a.z)) / a.distanceTo(b)
        return WallPoint(along, position.y - floorY)
    }

    private fun ceiling(ray: AimRay, first: RoomPoint, floorY: Double): RoomStep {
        val height = RoomAim.heightAbove(ray, first, floorY)
            ?.takeIf { it in RoomShape.MINIMUM_HEIGHT..RoomShape.MAXIMUM_HEIGHT }
            ?: return RoomStep(RoomAction.CEILING, "Suba a mira pela linha até o teto, no mesmo canto.")
        return RoomStep(RoomAction.CEILING, "Pare a mira no encontro da parede com o teto.",
            Point3d(first.x, floorY + height, first.z), valid = true)
    }

    private fun corner(ray: AimRay, draft: RoomDraft, floorY: Double): RoomStep {
        val marked = draft.corners
        val found = RoomAim.corner(ray, floorY, draft.height?.let { floorY + it })
            ?: return RoomStep(RoomAction.CORNER, if (marked.isEmpty()) "Aponte a mira para um canto do chão que esteja à vista."
                else NEXT_CORNER)
        val target = Point3d(found.point.x, floorY, found.point.z)
        if (found.tooFar) return RoomStep(RoomAction.CORNER, "Chegue mais perto do canto.", target)
        if (RoomPath.closes(marked, found.point)) return if (RoomPath.canClose(marked))
            RoomStep(RoomAction.CLOSE, "Primeiro canto encontrado. Toque em Fechar cômodo.", target, valid = true)
        else RoomStep(RoomAction.CLOSE, "As paredes se cruzam. Toque em Voltar para retirar o último canto.", target)
        RoomPath.problem(marked, found.point)?.let { return RoomStep(RoomAction.CORNER, it, target) }
        return RoomStep(RoomAction.CORNER, when {
            marked.isEmpty() -> "Aponte a mira para um canto do chão e toque em Marcar canto."
            marked.size < 3 -> NEXT_CORNER
            else -> "Marque o próximo canto ou volte ao primeiro para fechar."
        }, target, valid = true)
    }

    private fun opening(ray: AimRay, draft: RoomDraft, room: RoomShape, floorY: Double): RoomStep {
        val start = draft.openingStart
        val found = RoomAim.wall(ray, room.walls, floorY, room.height, start?.first)
            ?: return RoomStep(RoomAction.OPENING, "Cômodo fechado. Mire em uma porta ou janela, ou toque em Salvar.")
        val at = room.walls[found.wall].at(found.point.along)
        val target = Point3d(at.x, floorY + found.point.up, at.z)
        val drawn = start?.let { RoomOpening.between(found.wall, it.second, found.point) }
        val problem = when {
            found.oblique -> "Fique mais de frente para a parede."
            drawn != null -> RoomOpening.problem(room.openings, drawn)
            else -> null
        }
        return RoomStep(RoomAction.OPENING, problem ?: if (drawn == null)
            "Mire em um canto da porta ou janela e toque em Marcar. Sem mais nenhuma, toque em Salvar."
        else "Mire no canto oposto, na diagonal, e toque em Marcar.", target, problem == null, found.wall, drawn)
    }
}
