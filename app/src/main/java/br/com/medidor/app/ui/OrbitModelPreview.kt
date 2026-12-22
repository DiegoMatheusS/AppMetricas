package br.com.medidor.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.ModelBounds
import br.com.medidor.app.domain.ModelFace
import br.com.medidor.app.domain.ModelMaterial
import br.com.medidor.app.domain.OrbitCamera
import br.com.medidor.app.domain.PlanModel
import br.com.medidor.app.domain.Point3d
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Interactive orthographic 3D wall model, rendered entirely offline in Compose.
 * Drag = orbit camera, pinch = zoom. This is not AR and not a CAD/BIM model.
 */
@Composable
fun OrbitModelPreview(plan: ArchitectPlan, allFloors: Boolean, showLines: Boolean) {
    val model = rememberPlanModel(plan, allFloors)
    OrbitPreview { view ->
        PlanModelCanvas(model, view, Modifier.fillMaxWidth().height(340.dp), showLines)
        if (model?.isEmpty == true) Text("Desenhe e calibre pelo menos uma parede para visualizar o modelo.")
    }
    Text("Prévia 3D do projeto. Confira a escala, as paredes e as aberturas.")
}

@Composable
internal fun MeshModelPreview(faces: List<ModelFace>) =
    OrbitPreview { view -> MeshModelCanvas(faces, view, Modifier.fillMaxWidth().height(340.dp)) }

@Composable
private fun OrbitPreview(canvas: @Composable (OrbitView) -> Unit) {
    val view = remember { OrbitView() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Arraste para girar • use dois dedos para aproximar ou afastar")
        canvas(view)
        OutlinedButton(onClick = view::reset) { Text("Redefinir câmera") }
    }
}

/** Point of view over the model, kept while the options around it change. */
@Stable
internal class OrbitView {
    var yaw by mutableStateOf(.75f); private set
    var elevation by mutableStateOf(.65f); private set
    var zoom by mutableStateOf(1f); private set

    /** The near side of the model follows the finger. A twist of two fingers, in degrees, turns it by the same angle. */
    fun turn(pan: Offset, scale: Float, twist: Float) {
        yaw += pan.x * .007f - Math.toRadians(twist.toDouble()).toFloat()
        elevation = (elevation + pan.y * .004f).coerceIn(.12f, 1.48f)
        zoom = (zoom * scale).coerceIn(.35f, 5f)
    }

    fun reset() { yaw = .75f; elevation = .65f; zoom = 1f }
}

/** Turns with the finger. [draw] receives the camera and where each point of the model falls on the screen. */
@Composable
private fun OrbitCanvas(points: List<Point3d>, view: OrbitView, modifier: Modifier,
                        draw: DrawScope.(OrbitCamera, (Point3d) -> Offset) -> Unit) {
    val bounds = remember(points) { if (points.isEmpty()) null else ModelBounds(points) }
    Canvas(
        modifier.clipToBounds().background(Color(0xFFEDF1E8))
            .semantics { contentDescription = "Modelo 3D. Arraste para girar." }
            .pointerInput(view) {
                detectTransformGestures { _, pan, scale, twist -> view.turn(pan, scale, twist) }
            }
    ) {
        if (bounds == null) return@Canvas
        val camera = OrbitCamera(view.yaw.toDouble(), view.elevation.toDouble(), bounds.center)
        val scale = min(size.width, size.height) * .48 / bounds.radius.coerceAtLeast(.1) * view.zoom
        draw(camera) { point ->
            val seen = camera.see(point)
            Offset((size.width / 2 + seen.right * scale).toFloat(), (size.height / 2 + seen.down * scale).toFloat())
        }
    }
}

/** Builds the model out of the way of the screen. While a change is being built, the previous model stays. */
@Composable
internal fun rememberPlanModel(plan: ArchitectPlan, allFloors: Boolean): PlanModel? =
    produceState<PlanModel?>(null, plan, allFloors) {
        value = withContext(Dispatchers.Default) { PlanModel.of(plan, allFloors) }
    }.value

/** The project as a paper model, with the walls cut at the top so that the rooms can be seen. */
@Composable
internal fun PlanModelCanvas(model: PlanModel?, view: OrbitView, modifier: Modifier, showLines: Boolean) {
    val points = remember(model) { model?.surfaces().orEmpty().flatMap { it.corners } }
    OrbitCanvas(points, view, modifier) { camera, place ->
        val path = Path().apply { fillType = PathFillType.EvenOdd }
        // The same color around a face closes the hairline that would show between two faces side by side.
        val seam = Stroke(1f, join = StrokeJoin.Round)
        val line = 1.1.dp.toPx()
        fun fill(loops: List<List<Point3d>>, material: ModelMaterial, normal: Point3d) {
            path.rewind()
            loops.forEach { loop -> path.addPolygon(loop.map(place)) }
            val color = material.color(camera.light(normal))
            drawPath(path, color)
            if (material != ModelMaterial.GLASS) drawPath(path, color, style = seam)
        }
        for (storey in model?.storeys.orEmpty()) {
            storey.grounds.forEach { fill(it.holes + listOf(it.outline), ModelMaterial.FLOOR, Up) }
            for (index in storey.order.seenFrom(camera.toward)) for (surface in storey.blocks[index].surfaces) {
                if (surface.material != ModelMaterial.GLASS && !camera.faces(surface.normal)) continue
                fill(listOf(surface.corners), surface.material, surface.normal)
                if (showLines) surface.edges.forEach { (a, b) -> drawLine(Ink, place(a), place(b), line, StrokeCap.Round) }
            }
        }
    }
}

private val Ink = Color(0xFF234653)
private val Up = Point3d(0.0, 0.0, 1.0)

/** [light] goes from 0 to 1. Even in the shade a face keeps most of its color, or the rooms would look closed. */
internal fun ModelMaterial.color(light: Double): Color = when (this) {
    ModelMaterial.FLOOR -> Color(0xFFDCCDB2)
    ModelMaterial.WALL -> lerp(Color(0xFFB4BFB0), Color(0xFFFBFAF4), light.toFloat())
    ModelMaterial.CUT -> Color(0xFF4F6B5F)
    ModelMaterial.GLASS -> Color(0x808FC4DA)
}

@Composable
internal fun MeshModelCanvas(faces: List<ModelFace>, view: OrbitView, modifier: Modifier) {
    val points = remember(faces) { faces.flatMap { it.corners } }
    OrbitCanvas(points, view, modifier) { camera, place ->
        val line = Stroke(1.15.dp.toPx())
        // Painter ordering: back surfaces first for a translucent-free preview.
        faces.sortedByDescending { face -> face.corners.sumOf { camera.see(it).distance } / face.corners.size }.forEach { face ->
            val path = Path().apply { addPolygon(face.corners.map(place)) }
            drawPath(path, Color(0xFFD9E2D2))
            drawPath(path, Ink, style = line)
        }
    }
}

private fun Path.addPolygon(corners: List<Offset>) {
    corners.forEachIndexed { index, (x, y) -> if (index == 0) moveTo(x, y) else lineTo(x, y) }
    close()
}
