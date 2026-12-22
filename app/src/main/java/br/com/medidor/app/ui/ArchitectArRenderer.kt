package br.com.medidor.app.ui

import android.opengl.GLES20
import android.opengl.Matrix
import br.com.medidor.app.domain.ModelMaterial
import br.com.medidor.app.domain.OrbitCamera
import br.com.medidor.app.domain.PlanModel
import br.com.medidor.app.domain.Point3d
import com.google.ar.core.Anchor
import com.google.ar.core.AugmentedImage
import com.google.ar.core.Camera
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.nio.FloatBuffer
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the model of the project over the camera: on a horizontal surface, where it follows the middle of the screen
 * until the person places it, or on the printed sheet of the floor. Model coordinates are X to the right of the plan,
 * Y up and Z toward its bottom, as in the pose of an augmented image.
 */
internal class ArchitectArRenderer(
    displayRotation: () -> Int, private val publish: (ModelArFrame) -> Unit
) : LiveScanRenderer(displayRotation) {
    private var meshes = emptyMap<ModelMaterial, FloatBuffer>()
    private var center = Point3d(0.0, 0.0, 0.0)
    private var onPaper = false
    private var scale = 0f
    private var turnDegrees = 0f
    private var anchor: Anchor? = null
    private var sheet: AugmentedImage? = null
    private var placeNow = false
    private val pose = FloatArray(16)

    /** Changes what is shown and starts over. */
    fun show(model: PlanModel, onPaper: Boolean) {
        this.onPaper = onPaper
        // On paper the model has to fall on the drawing; anywhere else it turns around its own middle.
        center = if (onPaper) Point3d(0.0, 0.0, 0.0) else model.bounds().center
        meshes = meshes(model)
        turnDegrees = 0f
        release()
    }

    /** [size] is the size of a real meter in the camera, also in meters. */
    fun resize(size: Float) { scale = size }

    fun turn(degrees: Float) { turnDegrees += degrees }

    fun place() { placeNow = true }

    override fun release() {
        anchor?.detach()
        anchor = null
        sheet = null
        placeNow = false
    }

    override fun onWaiting(message: String) = publish(ModelArFrame(message, placed = anchor != null))

    override fun onFrame(session: Session, frame: Frame) {
        if (onPaper) followSheet(frame) else followSurface(frame)
        placeNow = false
    }

    private fun followSurface(frame: Frame) {
        val placed = anchor
        if (placed != null) {
            if (placed.trackingState == TrackingState.TRACKING) draw(frame.camera, placed.pose)
            publish(ModelArFrame("Arraste para girar e use dois dedos para mudar a escala. Ande em volta para ver os lados.", placed = true))
            return
        }
        val hit = frame.hitTest(width / 2f, height / 2f).firstOrNull { result ->
            val plane = result.trackable as? Plane
            plane != null && plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                plane.trackingState == TrackingState.TRACKING && plane.isPoseInPolygon(result.hitPose)
        }
        if (hit == null) {
            publish(ModelArFrame("Aponte para uma mesa ou para o chão e mova o celular devagar."))
            return
        }
        val front = facing(hit.hitPose, frame.camera.pose)
        if (placeNow) anchor = hit.trackable.createAnchor(front)
        draw(frame.camera, front)
        publish(ModelArFrame("Escolha o lugar e toque em Colocar.", canPlace = true))
    }

    /** Upright at [spot], with the bottom of the plan toward the viewer. */
    private fun facing(spot: Pose, viewer: Pose): Pose {
        val angle = atan2(viewer.tx() - spot.tx(), viewer.tz() - spot.tz()) / 2
        return Pose(spot.translation, floatArrayOf(0f, sin(angle), 0f, cos(angle)))
    }

    private fun followSheet(frame: Frame) {
        val found = sheet ?: frame.getUpdatedTrackables(AugmentedImage::class.java).firstOrNull {
            it.trackingState == TrackingState.TRACKING && it.trackingMethod == AugmentedImage.TrackingMethod.FULL_TRACKING
        }?.also {
            sheet = it
            anchor = it.createAnchor(it.centerPose)
        }
        when {
            found == null -> publish(ModelArFrame("Enquadre a folha impressa inteira, ocupando boa parte da tela."))
            found.trackingState == TrackingState.STOPPED -> {
                release()
                publish(ModelArFrame("A folha saiu de vista. Aponte para ela de novo."))
            }
            found.trackingState != TrackingState.TRACKING || found.trackingMethod == AugmentedImage.TrackingMethod.NOT_TRACKING ->
                publish(ModelArFrame("Mova o celular devagar até reencontrar a folha."))
            else -> {
                anchor?.takeIf { it.trackingState == TrackingState.TRACKING }?.let { draw(frame.camera, it.pose) }
                publish(ModelArFrame(if (found.trackingMethod == AugmentedImage.TrackingMethod.FULL_TRACKING) "Maquete sobre a folha."
                    else "A folha está fora da câmera. Não mova o papel.", placed = true))
            }
        }
    }

    private fun draw(camera: Camera, place: Pose) {
        place.toMatrix(pose, 0)
        Matrix.rotateM(pose, 0, turnDegrees, 0f, 1f, 0f)
        Matrix.scaleM(pose, 0, scale, scale, scale)
        Matrix.translateM(pose, 0, -center.x.toFloat(), 0f, center.y.toFloat())
        useSpace(camera, pose)
        draw(ModelMaterial.WALL)
        draw(ModelMaterial.CUT)
        // The floor of a storey lies exactly on the walls of the one below and has to win over them.
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glPolygonOffset(-1f, -2f)
        draw(ModelMaterial.FLOOR)
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
        // Glass comes last, because it does not hide what is behind it.
        draw(ModelMaterial.GLASS, alpha = .5f)
    }

    private fun draw(material: ModelMaterial, alpha: Float = 1f) {
        val vertices = meshes[material] ?: return
        draw(vertices, vertices.capacity() / VERTEX_FLOATS, GLES20.GL_TRIANGLES, alpha)
    }

    /** Triangles by material. The lamp stays still while the person walks around the model. */
    private fun meshes(model: PlanModel): Map<ModelMaterial, FloatBuffer> {
        val lamp = OrbitCamera(yaw = .5, elevation = 1.0, center = Point3d(0.0, 0.0, 0.0))
        return model.surfaces().groupBy { it.material }.mapValues { (material, surfaces) ->
            floatBuffer(surfaces.flatMap { surface ->
                val color = material.color(lamp.light(surface.normal))
                surface.corners.drop(1).zipWithNext().flatMap { (second, third) -> listOf(surface.corners.first(), second, third) }
                    .flatMap { listOf(it.x.toFloat(), it.z.toFloat(), (-it.y).toFloat(), color.red, color.green, color.blue) }
            }.toFloatArray())
        }
    }
}
