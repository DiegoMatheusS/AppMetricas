package br.com.medidor.app.ui

import android.opengl.GLES20
import android.os.SystemClock
import br.com.medidor.app.domain.AimHistory
import br.com.medidor.app.domain.LevelSurvey
import br.com.medidor.app.domain.MeshGeometry
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.RoomAction
import br.com.medidor.app.domain.RoomDraft
import br.com.medidor.app.domain.RoomGuide
import br.com.medidor.app.domain.RoomOpening
import br.com.medidor.app.domain.RoomPath
import br.com.medidor.app.domain.RoomPoint
import br.com.medidor.app.domain.RoomShape
import br.com.medidor.app.domain.RoomStep
import br.com.medidor.app.domain.ScanText
import br.com.medidor.app.domain.WallPoint
import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState

/** What the screen shows for one camera frame. */
internal data class RoomScanFrame(
    override val message: String = "Aponte para o chão e dê um passo devagar, para o app conferir a altura.",
    val action: RoomAction = RoomAction.CORNER,
    /** The aim is on a valid place for [action]. */
    val ready: Boolean = false,
    val corners: List<RoomPoint> = emptyList(),
    /** Null until the room is closed. */
    val room: RoomShape? = null,
    /** Next corner, while the room is open. */
    val aimed: RoomPoint? = null,
    val markingOpening: Boolean = false,
    override val measures: String? = null,
    val labels: List<ScreenLabel> = emptyList()
) : LiveScanFrame {
    override val primaryLabel get() = action.label
    override val primaryEnabled get() = ready
    override val secondaryEnabled get() = corners.isNotEmpty()
    override val finishLabel get() = if (room == null) null else "Salvar"
    override val finishEnabled get() = !markingOpening
}

/** [closingGap]: distance between the first corner and where it was aimed at again in the end. */
internal class FinishedRoom(val shape: RoomShape, val closingGap: Double)

/**
 * Live room capture. The person aims at each corner, on the floor or on the ceiling, walks around
 * until returning to the first one, and then marks doors and windows. Every corner has its own anchor, so ARCore can correct
 * the earlier ones while it learns the room. Coordinates are in world space, Y up.
 */
internal class RoomScanRenderer(
    displayRotation: () -> Int,
    private val publish: (RoomScanFrame) -> Unit
) : LiveScanRenderer(displayRotation) {
    private companion object {
        const val WALL_ALPHA = .16f
        const val OPENING_ALPHA = .35f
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
    /** How far from the first corner the aim was when it returned there; null while the room is open. */
    private var closingGap: Double? = null
    private val openings = mutableListOf<RoomOpening>()
    private var openingStart: Pair<Int, WallPoint>? = null
    private var step: RoomStep? = null

    private val floorY get() = floor?.centerPose?.ty()?.toDouble() ?: 0.0
    private val draft get() = RoomDraft(anchors.map { RoomPoint(it.pose.tx().toDouble(), it.pose.tz().toDouble()) },
        roomHeight, closingGap != null, openings, openingStart)

    /** Marks what was aimed at in [momentMillis]. */
    fun mark(momentMillis: Long) {
        val current = step?.takeIf { it.valid } ?: return
        val position = history.at(momentMillis) ?: return
        step = null
        history.reset()
        when (current.action) {
            RoomAction.CORNER -> session?.let {
                anchors += it.createAnchor(Pose.makeTranslation(position.x.toFloat(), floorY.toFloat(), position.z.toFloat()))
            }
            RoomAction.CEILING -> roomHeight = position.y - floorY
            RoomAction.CLOSE -> {
                val open = draft
                if (RoomDraft(open.corners, open.height, closed = true).room != null)
                    closingGap = RoomPoint(position.x, position.z).distanceTo(open.corners.first())
            }
            RoomAction.OPENING -> markOpening(position, current.wall ?: return)
        }
    }

    private fun markOpening(position: Point3d, wall: Int) {
        val room = draft.room ?: return
        val point = RoomGuide.onWall(room.walls[wall], position, floorY)
        val start = openingStart
        if (start == null) openingStart = wall to point
        else {
            val opening = RoomOpening.between(wall, start.second, point)
            if (RoomOpening.problem(room.openings, opening) != null) return
            openings += opening
            openingStart = null
        }
    }

    /** The closed room, with the first corner at the origin and the longest wall straight. */
    fun finished(): FinishedRoom? {
        val room = draft.room ?: return null
        val first = room.corners.first()
        return FinishedRoom(room.copy(corners = room.corners.map { RoomPoint(it.x - first.x, it.z - first.z) }).straightened(),
            closingGap ?: return null)
    }

    /** Takes back the last thing marked. */
    fun undo() {
        step = null
        history.reset()
        when {
            openingStart != null -> openingStart = null
            openings.isNotEmpty() -> openings.removeAt(openings.lastIndex)
            closingGap != null -> closingGap = null
            anchors.size == 1 && roomHeight != null -> roomHeight = null
            else -> anchors.removeLastOrNull()?.detach()
        }
    }

    override fun onWaiting(message: String) {
        history.reset()
        levels.clear()
        step = null
        val marked = draft
        publish(RoomScanFrame(message, corners = marked.corners, room = marked.room, markingOpening = openingStart != null))
    }

    override fun onFrame(session: Session, frame: Frame) {
        // Until the first corner, a lower surface may still show that the first one was a table.
        floor = if (anchors.isEmpty()) findFloor(session, frame) else floor?.let(::root)
        if (floor == null) {
            publish(RoomScanFrame())
            return
        }
        val marked = draft
        val current = RoomGuide.step(centerRay(frame.camera), marked, floorY)
        step = current
        val camera = frame.camera.pose
        if (current.target == null) history.reset()
        else history.add(current.target, camera.distanceTo(current.target), SystemClock.elapsedRealtime())
        useSpace(frame.camera, null)
        drawRoom(marked, current)
        publish(RoomScanFrame(current.message, current.action, current.valid, marked.corners, marked.room,
            current.target?.takeIf { current.action == RoomAction.CORNER || current.action == RoomAction.CLOSE }
                ?.let { RoomPoint(it.x, it.z) },
            openingStart != null, measures(marked, current), labels(marked, current)))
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

    private fun measures(marked: RoomDraft, current: RoomStep): String? {
        marked.room?.let { return ScanText.summary(current.opening ?: return ScanText.summary(it)) }
        val target = current.target ?: return null
        val last = marked.corners.lastOrNull() ?: return null
        return if (current.action == RoomAction.CEILING) "Altura: ${ScanText.length(target.y - floorY)}"
        else {
            val point = RoomPoint(target.x, target.z)
            // The angle helps with a corner that furniture hides from the floor to the ceiling.
            listOfNotNull("Parede: ${ScanText.length(last.distanceTo(point))}",
                RoomPath.angle(marked.corners, point)?.let { "$it°" }).joinToString(" · ")
        }
    }

    private fun drawRoom(marked: RoomDraft, current: RoomStep) {
        val bottom = floorY
        fun at(point: RoomPoint, y: Double) = Point3d(point.x, y, point.z)
        fun face(a: RoomPoint, b: RoomPoint, low: Double, high: Double) =
            listOf(at(a, low), at(b, low), at(b, high), at(a, low), at(b, high), at(a, high))
        val top = marked.height?.let { bottom + it }
        val walls = marked.room?.walls ?: marked.corners.zipWithNext()
        if (top != null) draw(walls.flatMap { (a, b) -> face(a, b, bottom, top) }, GLES20.GL_TRIANGLES, alpha = WALL_ALPHA)
        val lines = mutableListOf<Point3d>()
        fun line(a: Point3d, b: Point3d) { lines += a; lines += b }
        walls.forEach { (a, b) ->
            line(at(a, bottom), at(b, bottom))
            if (top != null) line(at(a, top), at(b, top))
        }
        if (top != null) marked.corners.forEach { line(at(it, bottom), at(it, top)) }
        val target = current.target
        when {
            current.action == RoomAction.CEILING -> marked.corners.firstOrNull()?.let {
                line(at(it, bottom), target ?: at(it, bottom + GUIDE_HEIGHT))
            }
            target != null && marked.room == null -> {
                val point = RoomPoint(target.x, target.z)
                marked.corners.lastOrNull()?.let { line(at(it, bottom), target) }
                if (top != null) line(target, at(point, top))
            }
        }
        marked.room?.let { room ->
            draw((room.openings + listOfNotNull(current.opening)).flatMap {
                val (a, b) = room.ends(it)
                val low = bottom + it.sill
                val high = bottom + it.top
                line(at(a, low), at(b, low)); line(at(b, low), at(b, high))
                line(at(b, high), at(a, high)); line(at(a, high), at(a, low))
                face(a, b, low, high)
            }, GLES20.GL_TRIANGLES, alpha = OPENING_ALPHA)
        }
        draw(lines, GLES20.GL_LINES)
    }

    private fun labels(marked: RoomDraft, current: RoomStep): List<ScreenLabel> {
        // With the room closed, only the openings matter; the lengths of the walls would hide them.
        marked.room?.let { room ->
            return (room.openings + listOfNotNull(current.opening)).mapNotNull {
                val (a, b) = room.ends(it)
                label(Point3d((a.x + b.x) / 2, floorY + it.sill + it.height / 2, (a.z + b.z) / 2), ScanText.summary(it))?.second
            }
        }
        fun wall(a: RoomPoint, b: RoomPoint) =
            label(Point3d((a.x + b.x) / 2, floorY, (a.z + b.z) / 2), ScanText.length(a.distanceTo(b)))
        val target = current.target
        val live = when {
            target == null || marked.corners.isEmpty() -> null
            current.action == RoomAction.CEILING ->
                label(Point3d(target.x, (target.y + floorY) / 2, target.z), ScanText.length(target.y - floorY))
            else -> wall(marked.corners.last(), RoomPoint(target.x, target.z))
        }
        return (marked.corners.zipWithNext().map { (a, b) -> wall(a, b) } + live).mapNotNull { it?.second }
    }

    private fun Pose.distanceTo(point: Point3d): Double = MeshGeometry.distance(
        Point3d(tx().toDouble(), ty().toDouble(), tz().toDouble()), point)
}
