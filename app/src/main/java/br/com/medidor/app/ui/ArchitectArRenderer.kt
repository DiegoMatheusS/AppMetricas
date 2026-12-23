package br.com.medidor.app.ui

import android.opengl.GLES20
import android.opengl.Matrix
import br.com.medidor.app.domain.ModelMaterial
import br.com.medidor.app.domain.ModelPlacement
import br.com.medidor.app.domain.ModelSpot
import br.com.medidor.app.domain.OrbitCamera
import br.com.medidor.app.domain.PlanModel
import br.com.medidor.app.domain.Point3d
import com.google.ar.core.Anchor
import com.google.ar.core.AugmentedImage
import com.google.ar.core.Camera
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.nio.FloatBuffer
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Draws the model of the project over the camera: standing where the person puts it, or on the printed sheet of the
 * floor. Before it is placed it follows the middle of the screen, over the surface that ARCore found or, without one,
 * over the place where it should be. Once placed it belongs to the world and not to what the camera sees. Model coordinates are X to the right of the plan,
 * Y up and Z toward its bottom, as in the pose of an augmented image.
 */
internal class ArchitectArRenderer(
    displayRotation: () -> Int, private val publish: (ModelArFrame) -> Unit,
    private val onMoved: (right: Double, near: Double) -> Unit
) : LiveScanRenderer(displayRotation) {
    private companion object {
        /** How much of the way to a new spot the model goes in each frame. */
        const val FOLLOW = .35f
        /** Of a surface where something stands, the normal points almost straight up. */
        const val MIN_UPRIGHT = .8f
        const val SAME_SURFACE = .08f
        const val LARGE = .15f
    }

    private var meshes = emptyMap<ModelMaterial, FloatBuffer>()
    private var center = Point3d(0.0, 0.0, 0.0)
    private var onPaper = false
    /** Size on the sheet, or null when [placement] tells it. */
    private var sheetScale: Float? = null
    private var placement: ModelPlacement? = null
    private var spot: Pose? = null
    private var fingers: List<Float>? = null
    private var anchor: Anchor? = null
    private var sheet: AugmentedImage? = null
    private var steps: Pair<Double, Double>? = null
    private var placeNow = false
    private val pose = FloatArray(16)

    /** Changes what is shown and starts over. */
    fun show(model: PlanModel, onPaper: Boolean) {
        this.onPaper = onPaper
        // On paper the model has to fall on the drawing; anywhere else it turns around its own middle.
        center = if (onPaper) Point3d(0.0, 0.0, 0.0) else model.bounds().center
        meshes = meshes(model)
        release()
    }

    /** [size] is the size of a real meter on the sheet, also in meters. */
    fun fitSheet(size: Float) { sheetScale = size }

    fun stand(placement: ModelPlacement) { this.placement = placement }

    /** Drags the model along its surface, from one point of the screen to another. A frame can join several drags. */
    fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        fingers = (fingers?.take(2) ?: listOf(fromX, fromY)) + listOf(toX, toY)
    }

    /** Moves the model by [right] and [near] meters, as seen by the person. */
    fun nudge(right: Double, near: Double) {
        steps = (steps?.first ?: 0.0) + right to (steps?.second ?: 0.0) + near
    }

    fun place() { placeNow = true }

    override fun release() {
        anchor?.detach()
        anchor = null
        sheet = null
        spot = null
        placeNow = false
    }

    override fun onWaiting(message: String) = publish(ModelArFrame(message, placed = anchor != null))

    override fun onFrame(session: Session, frame: Frame) {
        if (onPaper) followSheet(frame) else placement?.let { stand(session, frame, it) }
        placeNow = false
        fingers = null
        steps = null
    }

    private fun stand(session: Session, frame: Frame, placement: ModelPlacement) {
        val placed = anchor
        if (placed != null) {
            keep(session, placed)
            spot?.let {
                move(frame.camera, it, placement)
                draw(frame.camera, it, placement)
            }
            publish(ModelArFrame("Arraste para mover, use dois dedos para girar e mudar o tamanho. A maquete fica nesse lugar.", placed = true))
            return
        }
        val surface = surface(frame)
        val target = facing(surface?.hitPose ?: ModelSpot.guess(centerRay(frame.camera), placement.isRealSize).let {
            Pose.makeTranslation(it.x.toFloat(), it.y.toFloat(), it.z.toFloat())
        }, frame.camera.pose)
        // Without a recognised plane the reading changes a little in every frame, and the model would shake.
        val front = spot?.let { Pose.makeInterpolated(it, target, FOLLOW) } ?: target
        spot = front
        if (placeNow) anchor = (surface?.trackable as? Plane)?.createAnchor(front) ?: session.createAnchor(front)
        draw(frame.camera, front, placement)
        publish(ModelArFrame(if (surface != null) (if (placement.isRealSize) "Aponte para onde começa a frente da construção e toque em Colocar."
            else "Escolha o lugar e toque em Colocar.")
            else "Ainda não reconheci a superfície. Pode colocar mesmo assim e depois acertar a altura.", canPlace = true))
    }

    /** ARCore corrects the place while it learns the surroundings. If it gives up on it, the last known place stays. */
    private fun keep(session: Session, placed: Anchor) {
        if (placed.trackingState == TrackingState.TRACKING) spot = placed.pose
        else if (placed.trackingState == TrackingState.STOPPED) spot?.let {
            placed.detach()
            anchor = session.createAnchor(it)
        }
    }

    /**
     * The nearest surface in the middle of the screen where something could stand. A table is often seen by its depth
     * before its plane is found, while the plane of the floor behind it already exists.
     */
    private fun surface(frame: Frame): HitResult? {
        val hits = frame.hitTest(width / 2f, height / 2f)
        val plane = hits.firstOrNull { hit ->
            val plane = hit.trackable as? Plane
            plane != null && plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                plane.trackingState == TrackingState.TRACKING && plane.isPoseInPolygon(hit.hitPose)
        }
        val seen = hits.firstOrNull { hit ->
            val point = hit.trackable
            (point is DepthPoint || point is Point && point.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL) &&
                hit.hitPose.yAxis[1] > MIN_UPRIGHT
        }
        return if (plane != null && (seen == null || seen.distance > plane.distance - SAME_SURFACE)) plane else seen
    }

    /** Tells how far the fingers or the arrows take the model, in the directions of [spot]. */
    private fun move(camera: Camera, spot: Pose, placement: ModelPlacement) {
        val moved = fingers?.let { (fromX, fromY, toX, toY) ->
            ModelSpot.drag(rayAt(camera, fromX, fromY), rayAt(camera, toX, toY), spot.ty() + placement.up)
        } ?: steps?.let { (right, near) ->
            // Of the two horizontal directions of the camera, only the one to its right never points at the ground.
            val side = camera.displayOrientedPose.xAxis.let { hypot(it[0], it[2]).let { size -> it[0] / size to it[2] / size } }
            right * side.first - near * side.second to right * side.second + near * side.first
        } ?: return
        val local = spot.inverse().rotateVector(floatArrayOf(moved.first.toFloat(), 0f, moved.second.toFloat()))
        onMoved(local[0].toDouble(), local[2].toDouble())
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
                anchor?.takeIf { it.trackingState == TrackingState.TRACKING }?.let { draw(frame.camera, it.pose, null) }
                publish(ModelArFrame(if (found.trackingMethod == AugmentedImage.TrackingMethod.FULL_TRACKING) "Maquete sobre a folha."
                    else "A folha está fora da câmera. Não mova o papel.", placed = true))
            }
        }
    }

    /** On the sheet there is no [placement]: the drawing already says where everything goes. */
    private fun draw(camera: Camera, place: Pose, placement: ModelPlacement?) {
        val scale = placement?.scale?.toFloat() ?: sheetScale ?: return
        place.toMatrix(pose, 0)
        if (placement != null) {
            Matrix.translateM(pose, 0, placement.x.toFloat(), placement.up.toFloat(), placement.z.toFloat())
            Matrix.rotateM(pose, 0, placement.turnDegrees.toFloat(), 0f, 1f, 0f)
        }
        Matrix.scaleM(pose, 0, scale, scale, scale)
        Matrix.translateM(pose, 0, -center.x.toFloat(), 0f, center.y.toFloat())
        // A whole building needs a longer view; what is closer than a step is not worth the precision it costs there.
        if (scale > LARGE) useSpace(camera, pose, near = .2f, far = 200f) else useSpace(camera, pose)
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
