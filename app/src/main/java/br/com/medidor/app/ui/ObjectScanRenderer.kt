package br.com.medidor.app.ui

import android.opengl.GLES20
import android.util.Log
import br.com.medidor.app.domain.AimSurface
import br.com.medidor.app.domain.LevelSurvey
import br.com.medidor.app.domain.MeshGeometry
import br.com.medidor.app.domain.ObjectBox
import br.com.medidor.app.domain.ObjectPointCloud
import br.com.medidor.app.domain.ObjectScanAnalysis
import br.com.medidor.app.domain.ObjectScanCoverage
import br.com.medidor.app.domain.ObjectScanResult
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.ScanPoints
import br.com.medidor.app.domain.ScanText
import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.nio.FloatBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

/** What the screen shows for one camera frame. */
internal data class ObjectScanFrame(
    override val message: String = "Mova o celular devagar para reconhecer o ambiente.",
    val scanning: Boolean = false,
    val canStart: Boolean = false,
    val canFinish: Boolean = false,
    val box: ObjectBox? = null,
    val labels: List<ScreenLabel> = emptyList(),
    val sides: List<Boolean> = emptyList(),
    val currentSide: Int? = null
) : LiveScanFrame {
    override val measures get() = box?.let(ScanText::summary)
    override val primaryLabel get() = if (scanning) "Concluir" else "Começar"
    override val primaryEnabled get() = if (scanning) canFinish else canStart
    override val secondaryEnabled get() = scanning
}

internal class FinishedObjectScan(val result: ObjectScanResult, val sidesSeen: Int, val seenFromAbove: Boolean)

/**
 * Live object capture. Points live in a space whose origin is on the support surface below the
 * object, with Y up.
 */
internal class ObjectScanRenderer(
    displayRotation: () -> Int,
    private val publish: (ObjectScanFrame) -> Unit
) : LiveScanRenderer(displayRotation) {
    /** [base]: height of what holds the object; [surface] is null when ARCore did not track it. */
    private class Target(val point: Point3d, val base: Double, val surface: Plane?)
    private class Outcome(val generation: Int, val result: ObjectScanResult?)

    private companion object {
        const val ANALYSIS_INTERVAL_NANOS = 700_000_000L
        const val DISPLAYED_POINTS = 12_000
        const val SURFACE_REACH = .5f
        val BOX_EDGES = intArrayOf(0, 1, 1, 2, 2, 3, 3, 0, 4, 5, 5, 6, 6, 7, 7, 4, 0, 4, 1, 5, 2, 6, 3, 7)
    }

    private val depthReader = ObjectScanDepthReader()
    private val cloud = ObjectPointCloud()
    private val coverage = ObjectScanCoverage()
    private val levels = LevelSurvey()
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val analyzing = AtomicBoolean(false)
    @Volatile private var outcome: Outcome? = null

    private var startRequested = false
    private var target: Target? = null
    private var anchor: Anchor? = null
    private var surface: Plane? = null
    private var seed = Point3d(0.0, 0.0, 0.0)
    private var generation = 0
    private var lastAnalysis = 0L
    private var shown: ObjectScanResult? = null
    private var pointBuffer: FloatBuffer? = null
    private var pointCount = 0
    private val model = FloatArray(16)

    fun start() { startRequested = true }

    fun restart() {
        startRequested = false
        target = null
        generation++
        anchor?.detach()
        anchor = null
        surface = null
        outcome = null
        shown = null
        pointBuffer = null
        pointCount = 0
        cloud.clear()
        coverage.clear()
        depthReader.reset()
    }

    fun finished(): FinishedObjectScan? = shown?.takeIf { coverage.enough }
        ?.let { FinishedObjectScan(it, coverage.count, coverage.seenFromAbove) }

    override fun release() { worker.shutdownNow() }

    override fun onWaiting(message: String) {
        target = null
        levels.clear()
        publish(ObjectScanFrame(message, scanning = anchor != null, box = shown?.box, sides = coverage.sides))
    }

    override fun onFrame(session: Session, frame: Frame) =
        publish(anchor?.let { scan(frame, it) } ?: aim(session, frame))

    private fun aim(current: Session, frame: Frame): ObjectScanFrame {
        if (timeToCheck()) target = findTarget(current, frame)
        val found = target
        val starting = startRequested
        startRequested = false
        if (found == null)
            return ObjectScanFrame("Aponte o centro para o meio do objeto e mova o celular devagar para os lados.")
        if (!starting) return ObjectScanFrame("Objeto encontrado. Toque em Começar.", canStart = true)
        // Identity rotation keeps Y aligned with gravity.
        anchor = current.createAnchor(Pose.makeTranslation(found.point.x.toFloat(), found.base.toFloat(), found.point.z.toFloat()))
        surface = found.surface
        seed = Point3d(0.0, found.point.y - found.base, 0.0)
        return ObjectScanFrame("Dê a volta no objeto, devagar.", scanning = true, sides = coverage.sides)
    }

    /** What the centre of the screen shows, and the surface that holds it, both confirmed by trusted points. */
    private fun findTarget(current: Session, frame: Frame): Target? {
        val ray = centerRay(frame.camera)
        val points = trustedPoints(frame)
        levels.add(ray.origin, points)
        val point = AimSurface.target(ray.origin, ray.direction, points)
            ?.takeIf { MeshGeometry.distance(it, ray.origin) in .2..2.5 } ?: return null
        val surfaces = current.getAllTrackables(Plane::class.java).filter { plane ->
            plane.trackingState == TrackingState.TRACKING && plane.subsumedBy == null &&
                plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING && reaches(plane, point)
        }
        val base = levels.base(point, surfaces.map { it.centerPose.ty().toDouble() }) ?: return null
        return Target(point, base.height, base.support?.let { surfaces[it] })
    }

    /** The object hides part of its support, so the detected surface may stop just before it. */
    private fun reaches(plane: Plane, point: Point3d): Boolean {
        val local = plane.centerPose.inverse().transformPoint(floatArrayOf(point.x.toFloat(), point.y.toFloat(), point.z.toFloat()))
        return abs(local[0]) <= plane.extentX / 2 + SURFACE_REACH && abs(local[2]) <= plane.extentZ / 2 + SURFACE_REACH
    }

    private fun scan(frame: Frame, anchor: Anchor): ObjectScanFrame {
        if (anchor.trackingState != TrackingState.TRACKING)
            return ObjectScanFrame("Posição perdida. Volte a apontar para o objeto.", scanning = true, sides = coverage.sides)
        val camera = frame.camera
        val pose = anchor.pose
        val captured = depthReader.capture(frame, pose, cloud)
        receiveAnalysis()
        val cameraPose = pose.inverse().compose(camera.pose)
        val box = shown?.box
        val toCenter = floatArrayOf(
            (box?.centerX ?: seed.x).toFloat() - cameraPose.tx(),
            (box?.let { it.floorY + it.height / 2 } ?: seed.y).toFloat() - cameraPose.ty(),
            (box?.centerZ ?: seed.z).toFloat() - cameraPose.tz())
        val distance = sqrt(toCenter[0] * toCenter[0] + toCenter[1] * toCenter[1] + toCenter[2] * toCenter[2])
        val axis = cameraPose.zAxis
        val facing = -(axis[0] * toCenter[0] + axis[1] * toCenter[1] + axis[2] * toCenter[2]) / distance.coerceAtLeast(.01f) > .85f
        if (captured && facing)
            coverage.mark(-toCenter[0].toDouble(), -toCenter[1].toDouble(), -toCenter[2].toDouble())
        requestAnalysis(frame.timestamp, pose)
        pose.toMatrix(model, 0)
        useSpace(camera, model)
        pointBuffer?.let { draw(it, pointCount, GLES20.GL_POINTS) }
        box?.let(::drawBox)
        return ObjectScanFrame(
            message = guidance(facing, distance, box),
            scanning = true,
            canFinish = shown != null && coverage.enough,
            box = box,
            labels = box?.let(::labels).orEmpty(),
            sides = coverage.sides,
            currentSide = ObjectScanCoverage.sideOf(-toCenter[0].toDouble(), -toCenter[2].toDouble())
        )
    }

    private fun guidance(facing: Boolean, distance: Float, box: ObjectBox?): String = when {
        !facing -> "Mantenha o objeto no centro da tela."
        distance < .3f -> "Afaste-se um pouco do objeto."
        distance > 2.5f -> "Chegue mais perto do objeto."
        box == null -> "Dê a volta no objeto, devagar."
        !coverage.enough -> "Continue dando a volta no objeto."
        !coverage.seenFromAbove -> "Agora filme também a parte de cima."
        coverage.count < ObjectScanCoverage.SIDES -> "Já pode concluir. Complete a volta para medir melhor."
        else -> "Volta completa. Toque em Concluir."
    }

    private fun requestAnalysis(timestamp: Long, pose: Pose) {
        if (timestamp - lastAnalysis < ANALYSIS_INTERVAL_NANOS || !analyzing.compareAndSet(false, true)) return
        lastAnalysis = timestamp
        val points = cloud.confirmed()
        val origin = seed
        val current = generation
        // ARCore keeps refining the surface height, so it is read again for every analysis.
        val floor = surface?.let(::root)?.let { pose.inverse().transformPoint(it.centerPose.translation)[1].toDouble() } ?: 0.0
        worker.execute {
            try {
                outcome = Outcome(current, ObjectScanAnalysis.analyze(points, origin, floor))
            } catch (e: Exception) {
                Log.w(TAG, "Análise descartada", e)
            } finally { analyzing.set(false) }
        }
    }

    private fun receiveAnalysis() {
        val latest = outcome ?: return
        outcome = null
        if (latest.generation != generation) return
        val result = latest.result ?: return
        shown = result
        upload(result.points.limited(DISPLAYED_POINTS))
    }

    private fun upload(points: ScanPoints) {
        val data = FloatArray(points.size * VERTEX_FLOATS)
        for (i in 0 until points.size) {
            val color = points.colors[i]
            data[i * 6] = points.x(i)
            data[i * 6 + 1] = points.y(i)
            data[i * 6 + 2] = points.z(i)
            data[i * 6 + 3] = ((color shr 16) and 255) / 255f
            data[i * 6 + 4] = ((color shr 8) and 255) / 255f
            data[i * 6 + 5] = (color and 255) / 255f
        }
        pointBuffer = floatBuffer(data)
        pointCount = points.size
    }

    private fun drawBox(box: ObjectBox) {
        val corners = box.corners()
        draw(BOX_EDGES.map { corners[it] }, GLES20.GL_LINES)
    }

    /** One label per dimension, on the edges nearest to the camera. */
    private fun labels(box: ObjectBox): List<ScreenLabel> {
        val corners = box.corners()
        fun nearest(edges: List<Pair<Int, Int>>, text: String): ScreenLabel? = edges.mapNotNull { (a, b) ->
            label(Point3d((corners[a].x + corners[b].x) / 2, (corners[a].y + corners[b].y) / 2,
                (corners[a].z + corners[b].z) / 2), text)
        }.minByOrNull { it.first }?.second
        return listOfNotNull(
            nearest(listOf(4 to 5, 6 to 7), ScanText.length(box.length)),
            nearest(listOf(5 to 6, 7 to 4), ScanText.length(box.width)),
            nearest(listOf(0 to 4, 1 to 5, 2 to 6, 3 to 7), ScanText.length(box.height))
        )
    }
}
