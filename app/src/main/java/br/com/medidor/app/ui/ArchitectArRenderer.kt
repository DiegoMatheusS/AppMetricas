package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Surface
import br.com.medidor.app.domain.ModelMaterial
import br.com.medidor.app.domain.OrbitCamera
import br.com.medidor.app.domain.PlanModel
import br.com.medidor.app.domain.Point3d
import com.google.ar.core.Anchor
import com.google.ar.core.AugmentedImage
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Minimal ARCore + GLES2 renderer. Uses ARCore camera preview texture and draws
 * the calibrated model of the project at a tracked image or a tapped horizontal plane.
 * AR model coordinates: X to the right of the plan, Y up, Z toward its bottom, as in the pose of an augmented image.
 */
internal class ArchitectArRenderer(
    private val activity: ComponentActivity,
    private val project: PlanModel,
    val mode: String,
    initialScale: Float,
    private val status: (String) -> Unit
) : GLSurfaceView.Renderer {
    @Volatile var session: Session? = null
        set(value) {
            if (field !== value) {
                field = value
                // Renderer state is reused across activity resume; old anchors belong to old session.
                clearRequested = true
            }
        }
    @Volatile var modelSize: Float = initialScale
    var referenceBitmap: Bitmap? = null
    var paperWidthMeters: Float = .21f

    private val tap = AtomicReference<Pair<Float, Float>?>(null)
    @Volatile private var clearRequested = false
    private var anchor: Anchor? = null
    private var trackedImage: AugmentedImage? = null
    private val background = ArCameraBackground()
    private var modelProgram = 0
    private var viewportWidth = 1
    private var viewportHeight = 1

    /** Triangles of the model by material, each vertex with its position and color. */
    private val meshes: Map<ModelMaterial, FloatBuffer> by lazy {
        // A lamp that stays still while the person walks around the model.
        val lamp = OrbitCamera(yaw = .5, elevation = 1.0, center = Point3d(0.0, 0.0, 0.0))
        project.surfaces().groupBy { it.material }.mapValues { (material, surfaces) ->
            floatBuffer(surfaces.flatMap { surface ->
                val color = material.color(lamp.light(surface.normal))
                val (first, others) = surface.corners.first() to surface.corners.drop(1)
                others.zipWithNext().flatMap { (second, third) -> listOf(first, second, third) }.flatMap { point ->
                    listOf(point.x.toFloat(), point.z.toFloat(), (-point.y).toFloat(), color.red, color.green, color.blue, color.alpha)
                }
            }.toFloatArray())
        }
    }
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val pv = FloatArray(16)
    private val mvp = FloatArray(16)
    fun requestPlacement(x: Float, y: Float) { tap.set(x to y) }
    fun clearAnchor() { clearRequested = true }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(.04f, .08f, .1f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        background.initialize()
        modelProgram = createProgram(
            """
            attribute vec3 aPosition;
            attribute vec4 aColor;
            uniform mat4 uMvp;
            varying vec4 vColor;
            void main() {
                gl_Position = uMvp * vec4(aPosition.xyz, 1.0);
                vColor = aColor;
            }
            """.trimIndent(),
            """
            precision mediump float;
            varying vec4 vColor;
            void main() { gl_FragColor = vColor; }
            """.trimIndent()
        )
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        try {
            s.setCameraTextureName(background.texture)
            val rotation = activity.display?.rotation ?: Surface.ROTATION_0
            s.setDisplayGeometry(rotation, viewportWidth, viewportHeight)
            val frame = s.update()
            background.draw(frame)
            if (clearRequested) {
                try { anchor?.detach() } catch (_: Exception) { }
                anchor = null
                trackedImage = null
                clearRequested = false
            }
            val camera = frame.camera
            if (camera.trackingState != TrackingState.TRACKING) {
                status("Acompanhando a câmera… mova devagar e melhore a iluminação.")
                return
            }
            if (mode == ArchitectArActivity.MODE_PAPER) {
                // getUpdatedTrackables contains updates, not every tracked frame.
                // Keep the image and inspect its live tracking state each frame.
                val newlyVisible = frame.getUpdatedTrackables(AugmentedImage::class.java)
                    .firstOrNull {
                        it.index == 0 && it.trackingState == TrackingState.TRACKING &&
                            it.trackingMethod == AugmentedImage.TrackingMethod.FULL_TRACKING
                    }
                if (newlyVisible != null && (trackedImage == null || anchor == null)) {
                    try { anchor?.detach() } catch (_: Exception) { }
                    anchor = newlyVisible.createAnchor(newlyVisible.centerPose)
                    trackedImage = newlyVisible
                }
                val image = trackedImage
                when {
                    image == null -> {
                        status("Enquadre a folha impressa (pelo menos 25% da imagem da câmera).")
                        return
                    }
                    image.trackingState == TrackingState.STOPPED -> {
                        try { anchor?.detach() } catch (_: Exception) { }
                        anchor = null
                        trackedImage = null
                        status("Referência perdida. Aponte novamente para a folha.")
                        return
                    }
                    image.trackingState != TrackingState.TRACKING -> {
                        status("Rastreamento pausado. Mova devagar até recuperar a planta.")
                        return
                    }
                    image.trackingMethod == AugmentedImage.TrackingMethod.LAST_KNOWN_POSE -> {
                        status("Folha fora da câmera: última posição estimada. Não mova o papel.")
                    }
                    image.trackingMethod == AugmentedImage.TrackingMethod.FULL_TRACKING -> {
                        status("Planta reconhecida e rastreada visualmente.")
                    }
                    else -> {
                        status("Rastreamento visual perdido. Reenquadre a folha.")
                        return
                    }
                }
            } else {
                tap.getAndSet(null)?.let { (x, y) ->
                    val hit = frame.hitTest(x, y).firstOrNull { result ->
                        val plane = result.trackable as? Plane
                        plane != null && plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                            plane.trackingState == TrackingState.TRACKING &&
                            plane.isPoseInPolygon(result.hitPose)
                    }
                    if (hit != null) {
                        anchor?.detach()
                        anchor = hit.createAnchor()
                        status("Maquete posicionada. Mova o celular para observar.")
                    } else status("Nenhuma superfície horizontal detectada nesse ponto.")
                }
            }

            val target = anchor
            if (target?.trackingState != TrackingState.TRACKING) return
            camera.getProjectionMatrix(projection, 0, .05f, 100f)
            camera.getViewMatrix(view, 0)
            target.pose.toMatrix(model, 0)
            Matrix.multiplyMM(pv, 0, projection, 0, view, 0)
            Matrix.multiplyMM(mvp, 0, pv, 0, model, 0)
            drawModel(mvp, modelSize)
        } catch (_: CameraNotAvailableException) {
            status("Câmera indisponível. Feche outros apps que estejam usando a câmera.")
        } catch (e: Exception) {
            status("Falha durante a visualização AR: ${e.localizedMessage}")
        }
    }

    private fun drawModel(mvpMatrix: FloatArray, scale: Float) {
        GLES20.glUseProgram(modelProgram)
        val scaled = mvpMatrix.copyOf()
        Matrix.scaleM(scaled, 0, scale, scale, scale)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(modelProgram, "uMvp"),
            1, false, scaled, 0)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        draw(ModelMaterial.WALL)
        draw(ModelMaterial.CUT)
        // The floor of a storey lies exactly on the walls of the one below and has to win over them.
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glPolygonOffset(-1f, -2f)
        draw(ModelMaterial.FLOOR)
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
        // Glass comes last and hides nothing that is behind it.
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        draw(ModelMaterial.GLASS)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun draw(material: ModelMaterial) {
        val vertices = meshes[material] ?: return
        val position = GLES20.glGetAttribLocation(modelProgram, "aPosition")
        val color = GLES20.glGetAttribLocation(modelProgram, "aColor")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glEnableVertexAttribArray(color)
        vertices.position(0)
        GLES20.glVertexAttribPointer(position, 3, GLES20.GL_FLOAT, false, VERTEX_BYTES, vertices)
        vertices.position(3)
        GLES20.glVertexAttribPointer(color, 4, GLES20.GL_FLOAT, false, VERTEX_BYTES, vertices)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertices.capacity() / VERTEX_FLOATS)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(color)
    }

    private companion object {
        /** x, y and z, then red, green, blue and alpha. */
        const val VERTEX_FLOATS = 7
        const val VERTEX_BYTES = VERTEX_FLOATS * 4
    }
}
