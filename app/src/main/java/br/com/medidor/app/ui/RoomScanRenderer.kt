package br.com.medidor.app.ui

import android.opengl.GLES20
import android.os.SystemClock
import br.com.medidor.app.domain.AimHistory
import br.com.medidor.app.domain.AimRay
import br.com.medidor.app.domain.LevelSurvey
import br.com.medidor.app.domain.MeshGeometry
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.RoomAim
import br.com.medidor.app.domain.RoomPath
import br.com.medidor.app.domain.RoomPoint
import br.com.medidor.app.domain.RoomShape
import br.com.medidor.app.domain.ScanText
import com.google.ar.core.Anchor
import com.google.ar.core.Camera
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState

internal enum class RoomAction(val label: String) {
    CORNER("Marcar canto"), CEILING("Marcar teto"), CLOSE("Fechar cômodo")
}

/** What the screen shows for one camera frame. */
internal data class RoomScanFrame(
    override val message: String = "Aponte para o chão e dê um passo devagar, para o app conferir a altura.",
    val action: RoomAction = RoomAction.CORNER,
    /** The aim is on a valid place for [action]. */
    val ready: Boolean = false,
    val corners: List<RoomPoint> = emptyList(),
    val aimed: RoomPoint? = null,
    override val measures: String? = null,
    val labels: List<ScreenLabel> = emptyList()
) : LiveScanFrame {
    override val primaryLabel get() = action.label
    override val primaryEnabled get() = ready
    override val secondaryEnabled get() = corners.isNotEmpty()
}

/** [closingGap]: distance between the first corner and where it was aimed at again in the end. */
internal class FinishedRoom(val shape: RoomShape, val closingGap: Double)

/**
 * Live room capture. The person aims at each corner, on the floor or on the ceiling, and walks
 * around until returning to the first one. Every corner has its own anchor, so ARCore can correct
 * the earlier ones while it learns the room. Coordinates are in world space, Y up.
 */
internal class RoomScanRenderer(
    displayRotation: () -> Int,
    private val publish: (RoomScanFrame) -> Unit
) : LiveScanRenderer(displayRotation) {
    /** Result of aiming in this frame; [target] is null when there is nothing to mark. */
    private class Aim(val action: RoomAction, val message: String, val target: Point3d? = null, val valid: Boolean = false)

    private companion object {
        const val WALL_ALPHA = .16f
        const val GUIDE_HEIGHT = 3.0
        const val HIGHEST_HAND = 2.2f
        const val LOWEST_HAND = .6f
        const val MINIMUM_FLOOR_AREA = .3f
    }

    private val anchors = mutableListOf<Anchor>()
    private val history = AimHistory()
    private val levels = LevelSurvey()
    private var floor: Plane? = null
    private var roomHeight: Double? = null
    private var aim: Aim? = null
    private var closed = false

    private val floorY get() = floor?.centerPose?.ty()?.toDouble() ?: 0.0
    private val corners get() = anchors.map { RoomPoint(it.pose.tx().toDouble(), it.pose.tz().toDouble()) }

    /** Marks what was aimed at in [momentMillis]. Returns the room when this closes it. */
    fun mark(momentMillis: Long): FinishedRoom? {
        val current = aim?.takeIf { it.valid && !closed } ?: return null
        val position = history.at(momentMillis) ?: return null
        history.reset()
        when (current.action) {
            RoomAction.CORNER -> session?.let {
                anchors += it.createAnchor(Pose.makeTranslation(position.x.toFloat(), floorY.toFloat(), position.z.toFloat()))
            }
            RoomAction.CEILING -> roomHeight = position.y - floorY
            RoomAction.CLOSE -> return close(RoomPoint(position.x, position.z))
        }
        return null
    }

    private fun close(returned: RoomPoint): FinishedRoom? {
        val marked = corners
        val first = marked.first()
        val shape = runCatching {
            RoomShape(marked.map { RoomPoint(it.x - first.x, it.z - first.z) }, checkNotNull(roomHeight)).straightened()
        }.getOrNull() ?: return null
        closed = true
        return FinishedRoom(shape, returned.distanceTo(first))
    }

    /** Lets the person continue when the finished room could not be saved. */
    fun reopen() { closed = false }

    fun undo() {
        closed = false
        history.reset()
        if (anchors.size == 1 && roomHeight != null) roomHeight = null
        else anchors.removeLastOrNull()?.detach()
    }

    override fun onWaiting(message: String) {
        history.reset()
        levels.clear()
        aim = null
        publish(RoomScanFrame(message, corners = corners))
    }

    override fun onFrame(session: Session, frame: Frame) {
        // Until the first corner, a lower surface may still show that the first one was a table.
        floor = if (anchors.isEmpty()) findFloor(session, frame) else floor?.let(::root)
        if (floor == null) {
            publish(RoomScanFrame())
            return
        }
        val marked = corners
        val current = aim(centerRay(frame.camera), marked)
        aim = current
        val camera = frame.camera.pose
        if (current.target == null) history.reset()
        else history.add(current.target, camera.distanceTo(current.target), SystemClock.elapsedRealtime())
        useSpace(frame.camera, null)
        drawRoom(marked, current)
        publish(RoomScanFrame(current.message, current.action, current.valid, marked,
            current.target?.takeIf { current.action != RoomAction.CEILING }?.let { RoomPoint(it.x, it.z) },
            measures(marked, current), labels(marked, current)))
    }

    /** The lowest surface that is also confirmed by the points seen while the person moves. */
    private fun findFloor(session: Session, frame: Frame): Plane? {
        val known = floor?.let(::root)
        if (!timeToCheck()) return known
        val eye = frame.camera.pose
        levels.add(Point3d(eye.tx().toDouble(), eye.ty().toDouble(), eye.tz().toDouble()), trustedPoints(frame))
        val surfaces = session.getAllTrackables(Plane::class.java).filter {
            it.trackingState == TrackingState.TRACKING && it.subsumedBy == null &&
                it.type == Plane.Type.HORIZONTAL_UPWARD_FACING && it.extentX * it.extentZ >= MINIMUM_FLOOR_AREA &&
                eye.ty() - it.centerPose.ty() in LOWEST_HAND..HIGHEST_HAND
        }
        return levels.floor(surfaces.map { it.centerPose.ty().toDouble() })?.let { surfaces[it] } ?: known?.takeIf { it in surfaces }
    }

    private fun aim(ray: AimRay, marked: List<RoomPoint>): Aim =
        if (marked.isNotEmpty() && roomHeight == null) aimAtCeiling(ray, marked.first()) else aimAtCorner(ray, marked)

    private fun aimAtCeiling(ray: AimRay, first: RoomPoint): Aim {
        val height = RoomAim.heightAbove(ray, first, floorY)
            ?.takeIf { it in RoomShape.MINIMUM_HEIGHT..RoomShape.MAXIMUM_HEIGHT }
        return if (height == null) Aim(RoomAction.CEILING, "Suba a mira pela linha até o teto, no mesmo canto.")
        else Aim(RoomAction.CEILING, "Pare a mira no encontro da parede com o teto.",
            Point3d(first.x, floorY + height, first.z), valid = true)
    }

    private fun aimAtCorner(ray: AimRay, marked: List<RoomPoint>): Aim {
        val found = RoomAim.corner(ray, floorY, roomHeight?.let { floorY + it })
            ?: return Aim(RoomAction.CORNER, if (marked.isEmpty()) "Aponte a mira para um canto do chão."
                else "Aponte para o próximo canto, no chão ou no teto.")
        val target = Point3d(found.point.x, floorY, found.point.z)
        if (found.tooFar) return Aim(RoomAction.CORNER, "Chegue mais perto do canto.", target)
        if (RoomPath.closes(marked, found.point)) return if (RoomPath.canClose(marked))
            Aim(RoomAction.CLOSE, "Primeiro canto encontrado. Toque em Fechar cômodo.", target, valid = true)
        else Aim(RoomAction.CLOSE, "As paredes se cruzam. Toque em Voltar para retirar o último canto.", target)
        RoomPath.problem(marked, found.point)?.let { return Aim(RoomAction.CORNER, it, target) }
        return Aim(RoomAction.CORNER, when {
            marked.isEmpty() -> "Aponte a mira para um canto do chão e toque em Marcar canto."
            marked.size < 3 -> "Aponte para o próximo canto, no chão ou no teto."
            else -> "Marque o próximo canto ou volte ao primeiro para fechar."
        }, target, valid = true)
    }

    private fun measures(marked: List<RoomPoint>, current: Aim): String? {
        val target = current.target ?: return null
        val last = marked.lastOrNull() ?: return null
        return if (current.action == RoomAction.CEILING) "Altura: ${ScanText.length(target.y - floorY)}"
        else "Parede: ${ScanText.length(last.distanceTo(RoomPoint(target.x, target.z)))}"
    }

    private fun drawRoom(marked: List<RoomPoint>, current: Aim) {
        val bottom = floorY
        fun at(point: RoomPoint, y: Double) = Point3d(point.x, y, point.z)
        val top = roomHeight?.let { bottom + it }
        val walls = marked.zipWithNext()
        if (top != null) draw(walls.flatMap { (a, b) ->
            listOf(at(a, bottom), at(b, bottom), at(b, top), at(a, bottom), at(b, top), at(a, top))
        }, GLES20.GL_TRIANGLES, alpha = WALL_ALPHA)
        val lines = mutableListOf<Point3d>()
        fun line(a: Point3d, b: Point3d) { lines += a; lines += b }
        walls.forEach { (a, b) ->
            line(at(a, bottom), at(b, bottom))
            if (top != null) line(at(a, top), at(b, top))
        }
        if (top != null) marked.forEach { line(at(it, bottom), at(it, top)) }
        val target = current.target
        when {
            current.action == RoomAction.CEILING -> marked.firstOrNull()?.let {
                line(at(it, bottom), target ?: at(it, bottom + GUIDE_HEIGHT))
            }
            target != null -> {
                val point = RoomPoint(target.x, target.z)
                marked.lastOrNull()?.let { line(at(it, bottom), target) }
                if (top != null) line(target, at(point, top))
            }
        }
        draw(lines, GLES20.GL_LINES)
    }

    private fun labels(marked: List<RoomPoint>, current: Aim): List<ScreenLabel> {
        fun wall(a: RoomPoint, b: RoomPoint) =
            label(Point3d((a.x + b.x) / 2, floorY, (a.z + b.z) / 2), ScanText.length(a.distanceTo(b)))
        val target = current.target
        val live = when {
            target == null || marked.isEmpty() -> null
            current.action == RoomAction.CEILING ->
                label(Point3d(target.x, (target.y + floorY) / 2, target.z), ScanText.length(target.y - floorY))
            else -> wall(marked.last(), RoomPoint(target.x, target.z))
        }
        return (marked.zipWithNext().map { (a, b) -> wall(a, b) } + live).mapNotNull { it?.second }
    }

    private fun Pose.distanceTo(point: Point3d): Double = MeshGeometry.distance(
        Point3d(tx().toDouble(), ty().toDouble(), tz().toDouble()), point)
}
