package br.com.medidor.app.ui

import android.graphics.PointF
import br.com.medidor.app.domain.AutomaticContourGeometry
import br.com.medidor.app.domain.EdgeMap
import br.com.medidor.app.domain.EdgeView
import br.com.medidor.app.domain.MeshGeometry
import br.com.medidor.app.domain.OutlineVisibility
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.SurfacePlane
import br.com.medidor.app.domain.dot
import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.NotYetAvailableException
import kotlin.math.max

/**
 * The ruler in Auto: every straight edge in front of the camera with its length, on objects, walls
 * and the floor, or only the ones of the object that was touched. Used from the GL thread.
 */
internal class ArEdgeScan(private val worker: ArLineWorker) {
    private companion object {
        const val INTERVAL_MILLIS = 120L
        /** An image from the same place tells nothing new, and the phone stays cooler. */
        const val STILL_INTERVAL_MILLIS = 450L
        const val STILL_METERS = .004
        /** Cosine of the angle, of about one degree. */
        const val STILL_TURN = .99985
        const val LOOK_INTERVAL_MILLIS = 1_500L
        /** The object is looked at again once it is seen from another place. */
        const val LOOK_AGAIN = .06
        const val LOST_MILLIS = 2_500L
        /** Places of the view, across and down, where the depth is read. */
        const val DEPTH_COLUMNS = 10
        const val DEPTH_ROWS = 14
    }

    /** The edges are kept in relation to it, so they follow every correction of the tracking. */
    private var anchor: Anchor? = null
    private var lostSince = 0L
    private var round = 0
    private var offeredAt = 0L
    private var offeredFrame = 0L
    private var offered: ArCameraView? = null
    private var answer: ArLineWorker.Answer? = null
    private val maker = ArEdgeSceneMaker()
    private var touch: PointF? = null
    private var lookedAt = 0L
    private var lookedFrom: Point3d? = null
    private val visibility = OutlineVisibility(4_000)

    val state get() = worker.state
    /** What is on the screen stays as it is. */
    var pinned = false
        private set
    /** A touch is being answered. */
    val choosing get() = touch != null || worker.looking && answer?.focus == null
    val focused get() = answer?.focus != null

    fun reset() {
        try { anchor?.detach() } catch (_: Exception) { }
        anchor = null
        lostSince = 0L
        round++
        answer = null
        maker.reset()
        touch = null
        lookedFrom = null
        visibility.reset()
        pinned = false
    }

    /** Measures only the object at a point of the view. */
    fun choose(at: PointF) {
        if (!pinned) touch = at
    }

    /** True when there is something to keep. */
    fun pin(): Boolean {
        if (answer?.edges?.any { it.firm } == true) pinned = true
        return pinned
    }

    /** Lets go of what is fixed or, if nothing is, of the chosen object. False when there is neither. */
    fun release(): Boolean {
        if (pinned) { pinned = false; return true }
        if (!focused && touch == null) return false
        touch = null
        forget()
        return true
    }

    private fun forget() {
        worker.forget(round)
        answer = answer?.let { ArLineWorker.Answer(it.round, it.edges, it.hints) }
        visibility.reset()
        lookedFrom = null
    }

    /** True when the last touch found no object. */
    fun missedTouch() = worker.takeMiss(round)

    /** Takes the last answer and gives the worker the image of this frame, when it is free. */
    fun update(session: Session, frame: Frame, seen: ArCameraView, now: Long) {
        val place = anchor ?: session.createAnchor(frame.camera.pose).also { anchor = it }
        if (place.trackingState == TrackingState.STOPPED) { reset(); return }
        if (place.trackingState != TrackingState.TRACKING) {
            if (lostSince == 0L) lostSince = now else if (!pinned && now - lostSince > LOST_MILLIS) reset()
            return
        }
        lostSince = 0L
        worker.take()?.takeIf { it.round == round && !pinned }?.let {
            answer = it
            maker.update(it.edges, it.hints)
        }
        if (pinned) return
        releaseWhenGone(seen, now)
        val chosen = touch
        val again = if (chosen == null) nextLook(seen, now) else null
        val lines = !worker.busy && now - offeredAt >= (if (still(seen)) STILL_INTERVAL_MILLIS else INTERVAL_MILLIS)
        val objects = (chosen != null || again != null) && !worker.looking
        if (frame.timestamp <= offeredFrame || !lines && !objects) return
        val snapshot = try {
            frame.acquireCameraImage().use { ArSnapshot(frame, it, seen) }
        } catch (_: NotYetAvailableException) { return }
        offeredFrame = frame.timestamp
        val view = view(snapshot, place.pose)
        if (lines) {
            offeredAt = now
            offered = seen
            worker.offer(ArLineWorker.Image(snapshot.picture, view, surfaces(session, place.pose), points(frame, seen, place.pose), round, now))
        }
        if (objects) {
            val at = chosen ?: checkNotNull(again)
            val (x, y) = snapshot.toImage(at)
            touch = null
            lookedAt = now
            lookedFrom = seen.eye
            worker.look(ArLineWorker.Touch(snapshot.picture, view, x, y, distance(frame, at), round, again = chosen == null))
        }
    }

    private fun still(seen: ArCameraView): Boolean {
        val before = offered ?: return false
        return MeshGeometry.distance(before.eye, seen.eye) < STILL_METERS && dot(before.forward, seen.forward) > STILL_TURN
    }

    /** Where the chosen object is in the view, when it is time to look at it again. */
    private fun nextLook(seen: ArCameraView, now: Long): PointF? {
        val object3d = answer?.focus?.let(::toWorld) ?: return null
        val from = lookedFrom ?: return null
        if (now - lookedAt < LOOK_INTERVAL_MILLIS ||
            MeshGeometry.distance(from, seen.eye) < LOOK_AGAIN * MeshGeometry.distance(object3d, seen.eye)) return null
        return seen.project(object3d)?.takeIf { it.x > 0 && it.y > 0 && it.x < seen.width && it.y < seen.height }
    }

    /** The other edges come back when the chosen object is out of sight. */
    private fun releaseWhenGone(seen: ArCameraView, now: Long) {
        val current = answer?.takeIf { it.focus != null } ?: return
        val ends = current.edges.flatMap { listOf(it.a, it.b) }.ifEmpty { listOf(checkNotNull(current.focus)) }
        val points = ends.map { end -> seen.project(toWorld(end))?.let { it.x to it.y } }
        if (visibility.left(points, seen.width, seen.height, now)) forget()
    }

    private fun toWorld(point: Point3d) = checkNotNull(anchor).pose.transformPoint(floats(point)).let(::point3d)

    fun scene(seen: ArCameraView): ArEdgeScene? {
        val current = answer ?: return null
        val place = anchor?.takeIf { it.trackingState == TrackingState.TRACKING } ?: return null
        val pose = place.pose
        fun world(point: Point3d) = point3d(pose.transformPoint(floats(point)))
        return maker.make(ArEdgeSceneMaker.View(point3d(pose.inverse().transformPoint(floats(seen.eye))), seen.width, seen.height) { a, b ->
            seen.project(world(a), world(b))
        }, current.focus, current.whole)
    }

    /** The image as seen from the anchor: the directions and places of the map do not depend on later corrections. */
    private fun view(snapshot: ArSnapshot, pose: Pose): EdgeView {
        val toLocal = pose.inverse()
        val seen = snapshot.view
        return EdgeView(toLocal.transformPoint(floats(seen.eye)).let(::point3d), snapshot.picture.width, snapshot.picture.height,
            ray = { x, y -> seen.direction(snapshot.toView(listOf(x to y)).single())?.let { point3d(toLocal.rotateVector(floats(it))) } },
            pixel = { point -> seen.project(point3d(pose.transformPoint(floats(point))))?.let(snapshot::toImage) },
            luma = snapshot.picture::luma)
    }

    private fun surfaces(session: Session, pose: Pose): List<EdgeMap.Surface> {
        val toLocal = pose.inverse()
        return session.getAllTrackables(Plane::class.java).filter { it.trackingState == TrackingState.TRACKING && it.subsumedBy == null }.map { plane ->
            val center = plane.centerPose
            val toPlane = center.inverse().compose(pose)
            // Copied now: the plane changes while the worker is still busy with this image.
            val outline = plane.polygon.duplicate().apply { rewind() }.let { values ->
                List(values.remaining() / 2) { values.get(it * 2).toDouble() to values.get(it * 2 + 1).toDouble() }
            }
            EdgeMap.Surface(SurfacePlane(point3d(toLocal.transformPoint(center.translation)), point3d(toLocal.rotateVector(center.yAxis)))) { point ->
                val at = toPlane.transformPoint(floats(point))
                AutomaticContourGeometry.contains(outline, at[0].toDouble() to at[2].toDouble())
            }
        }
    }

    private fun points(frame: Frame, seen: ArCameraView, pose: Pose): List<Point3d> {
        val looks = (0 until DEPTH_ROWS * DEPTH_COLUMNS).map {
            PointF((it % DEPTH_COLUMNS + .5f) / DEPTH_COLUMNS * seen.width, (it / DEPTH_COLUMNS + .5f) / DEPTH_ROWS * seen.height)
        }
        val toLocal = pose.inverse()
        return ArReliablePoints(frame, seen.eye, seen.forward, seen::direction).toward(looks).map { point3d(toLocal.transformPoint(floats(it))) }
    }

    private fun distance(frame: Frame, at: PointF): Double =
        frame.hitTest(at.x, at.y).firstOrNull { it.distance in .12f..8f }?.distance?.toDouble() ?: max(.5, answer?.edges?.firstOrNull()
            ?.let { MeshGeometry.distance(toWorld(it.middle), point3d(frame.camera.pose.translation)) } ?: 1.0)

    private fun point3d(point: FloatArray) = Point3d(point[0].toDouble(), point[1].toDouble(), point[2].toDouble())
    private fun floats(point: Point3d) = floatArrayOf(point.x.toFloat(), point.y.toFloat(), point.z.toFloat())
}
