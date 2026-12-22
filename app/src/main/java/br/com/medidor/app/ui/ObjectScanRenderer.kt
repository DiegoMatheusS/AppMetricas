package br.com.medidor.app.ui

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import br.com.medidor.app.domain.ObjectBox
import br.com.medidor.app.domain.ObjectPointCloud
import br.com.medidor.app.domain.ObjectScanAnalysis
import br.com.medidor.app.domain.ObjectScanCoverage
import br.com.medidor.app.domain.ObjectScanResult
import br.com.medidor.app.domain.ObjectScanText
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.ScanPoints
import com.google.ar.core.Anchor
import com.google.ar.core.Camera
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import java.nio.FloatBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.sqrt

internal data class ObjectScanLabel(val x: Float, val y: Float, val text: String)

/** What the screen shows for one camera frame. */
internal data class ObjectScanFrame(
    val message: String = "Mova o celular devagar para reconhecer o ambiente.",
    val scanning: Boolean = false,
    val canStart: Boolean = false,
    val canFinish: Boolean = false,
    val box: ObjectBox? = null,
    val labels: List<ObjectScanLabel> = emptyList(),
    val sides: List<Boolean> = emptyList(),
    val currentSide: Int? = null
)

internal class FinishedObjectScan(val result: ObjectScanResult, val sidesSeen: Int, val seenFromAbove: Boolean)

/**
 * Live object capture. All state belongs to the GL thread; callers use [GLSurfaceView.queueEvent].
 * Points live in a space whose origin is on the support surface below the object, with Y up.
 */
internal class ObjectScanRenderer(
    private val displayRotation: () -> Int,
    private val publish: (ObjectScanFrame) -> Unit
) : GLSurfaceView.Renderer {
    private class Target(val point: Pose, val surface: Plane)
    private class Outcome(val generation: Int, val result: ObjectScanResult?)

    private companion object {
        const val TAG = "ObjectScan"
        const val ANALYSIS_INTERVAL_NANOS = 700_000_000L
        const val DISPLAYED_POINTS = 12_000
        const val MINIMUM_HEIGHT = .03f
        const val SURFACE_REACH = .5f
        val BOX_EDGES = intArrayOf(0, 1, 1, 2, 2, 3, 3, 0, 4, 5, 5, 6, 6, 7, 7, 4, 0, 4, 1, 5, 2, 6, 3, 7)
    }

    @Volatile var session: Session? = null

    private val background = ArCameraBackground()
    private val depthReader = ObjectScanDepthReader()
    private val cloud = ObjectPointCloud()
    private val coverage = ObjectScanCoverage()
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val analyzing = AtomicBoolean(false)
    @Volatile private var outcome: Outcome? = null

    private var width = 1
    private var height = 1
    private var program = 0
    private var startRequested = false
    private var anchor: Anchor? = null
    private var surface: Plane? = null
    private var seed = Point3d(0.0, 0.0, 0.0)
    private var generation = 0
    private var lastAnalysis = 0L
    private var shown: ObjectScanResult? = null
    private var pointBuffer: FloatBuffer? = null
    private var pointCount = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val modelView = FloatArray(16)
    private val mvp = FloatArray(16)

    fun start() { startRequested = true }

    fun restart() {
        startRequested = false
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

    fun release() { worker.shutdownNow() }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(.08f, .145f, .12f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        background.initialize()
        program = createProgram(
            """
            attribute vec3 aPosition;
            attribute vec3 aColor;
            uniform mat4 uMvp;
            varying vec3 vColor;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                gl_PointSize = 7.0;
                vColor = aColor;
            }
            """.trimIndent(),
            """
            precision mediump float;
            varying vec3 vColor;
            void main() { gl_FragColor = vec4(vColor, 1.0); }
            """.trimIndent()
        )
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = width.coerceAtLeast(1)
        this.height = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, this.width, this.height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val current = session ?: return
        try {
            current.setCameraTextureName(background.texture)
            current.setDisplayGeometry(displayRotation(), width, height)
            val frame = current.update()
            background.draw(frame)
            publish(when {
                frame.camera.trackingState != TrackingState.TRACKING ->
                    ObjectScanFrame(trackingMessage(frame.camera), scanning = anchor != null,
                        box = shown?.box, sides = coverage.sides)
                anchor == null -> aim(current, frame)
                else -> scan(frame, checkNotNull(anchor))
            })
        } catch (_: CameraNotAvailableException) {
            publish(ObjectScanFrame("Câmera indisponível. Feche outros apps que a estejam usando e volte."))
        } catch (e: Exception) {
            Log.w(TAG, "Quadro descartado", e)
        }
    }

    private fun aim(current: Session, frame: Frame): ObjectScanFrame {
        val target = findTarget(current, frame)
        if (target == null || !startRequested) {
            startRequested = false
            return if (target == null)
                ObjectScanFrame("Aponte o centro para o meio do objeto e mova o celular devagar.")
            else ObjectScanFrame("Objeto encontrado. Toque em Começar.", canStart = true)
        }
        startRequested = false
        val base = target.surface.centerPose.ty()
        // Identity rotation keeps Y aligned with gravity.
        anchor = current.createAnchor(Pose.makeTranslation(target.point.tx(), base, target.point.tz()))
        surface = target.surface
        seed = Point3d(0.0, (target.point.ty() - base).toDouble(), 0.0)
        return ObjectScanFrame("Dê a volta no objeto, devagar.", scanning = true, sides = coverage.sides)
    }

    /** The object is what the centre of the screen hits; its base is the nearest surface clearly below. */
    private fun findTarget(current: Session, frame: Frame): Target? {
        val hit = frame.hitTest(width / 2f, height / 2f).firstOrNull { result ->
            val trackable = result.trackable
            trackable.trackingState == TrackingState.TRACKING && (trackable is DepthPoint ||
                (trackable is Plane && trackable.isPoseInPolygon(result.hitPose)))
        }?.takeIf { it.distance in .2f..2.5f } ?: return null
        val point = hit.hitPose
        val below = current.getAllTrackables(Plane::class.java).filter { plane ->
            plane.trackingState == TrackingState.TRACKING && plane.subsumedBy == null &&
                plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                plane.centerPose.ty() < point.ty() - MINIMUM_HEIGHT && reaches(plane, point)
        }.maxByOrNull { it.centerPose.ty() } ?: return null
        return Target(point, below)
    }

    /** The object hides part of its support, so the detected surface may stop just before it. */
    private fun reaches(plane: Plane, point: Pose): Boolean {
        val local = plane.centerPose.inverse().transformPoint(point.translation)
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
        prepareMatrices(camera, pose)
        drawPoints()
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

    /** ARCore merges planes while it learns the room; follow the one that replaced ours. */
    private fun root(plane: Plane): Plane = generateSequence(plane) { it.subsumedBy }.last()

    private fun upload(points: ScanPoints) {
        val data = FloatArray(points.size * 6)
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

    private fun prepareMatrices(camera: Camera, pose: Pose) {
        camera.getProjectionMatrix(projection, 0, .05f, 20f)
        camera.getViewMatrix(view, 0)
        pose.toMatrix(model, 0)
        Matrix.multiplyMM(modelView, 0, view, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, projection, 0, modelView, 0)
    }

    private fun drawPoints() { pointBuffer?.let { draw(it, pointCount, GLES20.GL_POINTS) } }

    private fun drawBox(box: ObjectBox) {
        val corners = box.corners()
        val data = FloatArray(BOX_EDGES.size * 6)
        BOX_EDGES.forEachIndexed { i, corner ->
            data[i * 6] = corners[corner].x.toFloat()
            data[i * 6 + 1] = corners[corner].y.toFloat()
            data[i * 6 + 2] = corners[corner].z.toFloat()
            data[i * 6 + 3] = .753f
            data[i * 6 + 4] = .961f
            data[i * 6 + 5] = .396f
        }
        GLES20.glLineWidth(6f)
        draw(floatBuffer(data), BOX_EDGES.size, GLES20.GL_LINES)
    }

    /** Interleaved position and colour, three floats each. */
    private fun draw(buffer: FloatBuffer, count: Int, mode: Int) {
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvp"), 1, false, mvp, 0)
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val color = GLES20.glGetAttribLocation(program, "aColor")
        buffer.position(0)
        GLES20.glVertexAttribPointer(position, 3, GLES20.GL_FLOAT, false, 24, buffer)
        buffer.position(3)
        GLES20.glVertexAttribPointer(color, 3, GLES20.GL_FLOAT, false, 24, buffer)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glEnableVertexAttribArray(color)
        GLES20.glDrawArrays(mode, 0, count)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(color)
    }

    /** One label per dimension, on the edges nearest to the camera. */
    private fun labels(box: ObjectBox): List<ObjectScanLabel> {
        val corners = box.corners()
        fun nearest(edges: List<Pair<Int, Int>>, text: String): ObjectScanLabel? = edges.mapNotNull { (a, b) ->
            val middle = floatArrayOf(((corners[a].x + corners[b].x) / 2).toFloat(),
                ((corners[a].y + corners[b].y) / 2).toFloat(), ((corners[a].z + corners[b].z) / 2).toFloat(), 1f)
            val clip = FloatArray(4)
            Matrix.multiplyMV(clip, 0, mvp, 0, middle, 0)
            if (clip[3] <= .05f) null else clip[3] to ObjectScanLabel(
                (clip[0] / clip[3] + 1) / 2 * width, (1 - clip[1] / clip[3]) / 2 * height, text)
        }.minByOrNull { it.first }?.second
        return listOfNotNull(
            nearest(listOf(4 to 5, 6 to 7), ObjectScanText.length(box.length)),
            nearest(listOf(5 to 6, 7 to 4), ObjectScanText.length(box.width)),
            nearest(listOf(0 to 4, 1 to 5, 2 to 6, 3 to 7), ObjectScanText.length(box.height))
        )
    }

    private fun trackingMessage(camera: Camera): String = when (camera.trackingFailureReason) {
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "Está escuro. Acenda uma luz para continuar."
        TrackingFailureReason.EXCESSIVE_MOTION -> "Mova o celular mais devagar."
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "Poucos detalhes à vista. Aponte para uma área com mais textura."
        else -> "Mova o celular devagar para reconhecer o ambiente."
    }
}
