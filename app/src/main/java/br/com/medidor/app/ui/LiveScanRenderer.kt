package br.com.medidor.app.ui

import android.graphics.PointF
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import android.util.Log
import br.com.medidor.app.domain.AimRay
import br.com.medidor.app.domain.AimSurface
import br.com.medidor.app.domain.Point3d
import com.google.ar.core.Camera
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Camera background, tracking messages and simple coloured geometry shared by the live scanners.
 * Everything runs on the GL thread; other threads use [GLSurfaceView.queueEvent].
 */
internal abstract class LiveScanRenderer(private val displayRotation: () -> Int) : GLSurfaceView.Renderer {
    protected companion object {
        const val TAG = "LiveScan"
        const val START_MESSAGE = "Mova o celular devagar para reconhecer o ambiente."
        val LIME = floatArrayOf(.753f, .961f, .396f)
        /** Position and colour, three floats each. */
        const val VERTEX_FLOATS = 6
        private const val CHECK_INTERVAL_MILLIS = 100L
        private const val VIEW_COLUMNS = 9
        private const val VIEW_ROWS = 14
    }

    @Volatile var session: Session? = null

    protected var width = 1
        private set
    protected var height = 1
        private set
    private var checkedAt = 0L
    private val background = ArCameraBackground()
    private var program = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val modelView = FloatArray(16)
    private val mvp = FloatArray(16)

    /** Called for each frame in which the camera position is known. */
    protected abstract fun onFrame(session: Session, frame: Frame)

    /** Called while there is no usable position; [message] says what the person can do. */
    protected abstract fun onWaiting(message: String)

    open fun release() = Unit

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
            uniform float uAlpha;
            varying vec3 vColor;
            void main() { gl_FragColor = vec4(vColor, uAlpha); }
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
            if (frame.camera.trackingState == TrackingState.TRACKING) onFrame(current, frame)
            else onWaiting(trackingMessage(frame.camera))
        } catch (_: CameraNotAvailableException) {
            onWaiting("Câmera indisponível. Feche outros apps que a estejam usando e volte.")
        } catch (e: Exception) {
            Log.w(TAG, "Quadro descartado", e)
        }
    }

    /** Selects the space of the next drawings: world, or the one described by [model]. */
    protected fun useSpace(camera: Camera, model: FloatArray?, near: Float = .05f, far: Float = 40f) {
        camera.getProjectionMatrix(projection, 0, near, far)
        camera.getViewMatrix(view, 0)
        if (model == null) view.copyInto(modelView) else Matrix.multiplyMM(modelView, 0, view, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, projection, 0, modelView, 0)
    }

    /** The centre of the screen as a ray. */
    protected fun centerRay(camera: Camera) = rayAt(camera, width / 2f, height / 2f)

    /** What is behind a point of the screen, as a ray. */
    protected fun rayAt(camera: Camera, x: Float, y: Float): AimRay {
        camera.getProjectionMatrix(projection, 0, .05f, 40f)
        val pose = camera.displayOrientedPose
        return AimRay(point(pose.translation), direction(pose, x, y))
    }

    /** Points around the aim and over the whole view whose distance ARCore itself trusts. */
    protected fun trustedPoints(frame: Frame): List<Point3d> {
        val camera = frame.camera
        camera.getProjectionMatrix(projection, 0, .05f, 40f)
        val pose = camera.displayOrientedPose
        val scale = projection[5] * height / 2
        val looks = AimSurface.looks.map { (x, y) -> PointF(width / 2f + x.toFloat() * scale, height / 2f + y.toFloat() * scale) } +
            List(VIEW_COLUMNS * VIEW_ROWS) {
                PointF((it % VIEW_COLUMNS + .5f) * width / VIEW_COLUMNS, (it / VIEW_COLUMNS + .5f) * height / VIEW_ROWS)
            }
        return ArReliablePoints(frame, point(pose.translation), point(pose.rotateVector(floatArrayOf(0f, 0f, -1f))),
            { direction(pose, it.x, it.y) }).toward(looks)
    }

    /** True a few times per second: checking the surfaces in every frame would only repeat the same readings. */
    protected fun timeToCheck(): Boolean {
        val now = SystemClock.elapsedRealtime()
        return (now - checkedAt >= CHECK_INTERVAL_MILLIS).also { if (it) checkedAt = now }
    }

    /** The lens axis is rarely in the exact centre of the image, so the projection decides where a pixel looks. */
    private fun direction(pose: Pose, x: Float, y: Float): Point3d = point(pose.rotateVector(floatArrayOf(
        (2 * x / width - 1 + projection[8]) / projection[0], (1 - 2 * y / height + projection[9]) / projection[5], -1f)))

    private fun point(values: FloatArray) = Point3d(values[0].toDouble(), values[1].toDouble(), values[2].toDouble())

    protected fun draw(buffer: FloatBuffer, count: Int, mode: Int, alpha: Float = 1f) {
        if (count == 0) return
        val translucent = alpha < 1f
        if (translucent) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
        }
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvp"), 1, false, mvp, 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uAlpha"), alpha)
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val color = GLES20.glGetAttribLocation(program, "aColor")
        buffer.position(0)
        GLES20.glVertexAttribPointer(position, 3, GLES20.GL_FLOAT, false, VERTEX_FLOATS * 4, buffer)
        buffer.position(3)
        GLES20.glVertexAttribPointer(color, 3, GLES20.GL_FLOAT, false, VERTEX_FLOATS * 4, buffer)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glEnableVertexAttribArray(color)
        GLES20.glDrawArrays(mode, 0, count)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(color)
        if (translucent) {
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    /** Draws [points] in one colour, in the order that [mode] expects. */
    protected fun draw(points: List<Point3d>, mode: Int, color: FloatArray = LIME, alpha: Float = 1f) {
        if (points.isEmpty()) return
        val data = FloatArray(points.size * VERTEX_FLOATS)
        points.forEachIndexed { i, point ->
            data[i * VERTEX_FLOATS] = point.x.toFloat()
            data[i * VERTEX_FLOATS + 1] = point.y.toFloat()
            data[i * VERTEX_FLOATS + 2] = point.z.toFloat()
            color.copyInto(data, i * VERTEX_FLOATS + 3)
        }
        if (mode == GLES20.GL_LINES) GLES20.glLineWidth(6f)
        draw(floatBuffer(data), points.size, mode, alpha)
    }

    /** A label at [point] and its distance from the camera, or null when it is behind the camera. */
    protected fun label(point: Point3d, text: String): Pair<Float, ScreenLabel>? {
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, mvp, 0, floatArrayOf(point.x.toFloat(), point.y.toFloat(), point.z.toFloat(), 1f), 0)
        if (clip[3] <= .05f) return null
        return clip[3] to ScreenLabel((clip[0] / clip[3] + 1) / 2 * width, (1 - clip[1] / clip[3]) / 2 * height, text)
    }

    /** ARCore merges planes while it learns the room; follow the one that replaced ours. */
    protected fun root(plane: Plane): Plane = generateSequence(plane) { it.subsumedBy }.last()

    private fun trackingMessage(camera: Camera): String = when (camera.trackingFailureReason) {
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "Está escuro. Acenda uma luz para continuar."
        TrackingFailureReason.EXCESSIVE_MOTION -> "Mova o celular mais devagar."
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "Poucos detalhes à vista. Aponte para uma área com mais textura."
        else -> START_MESSAGE
    }
}
