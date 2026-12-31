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

/** Turns with the finger, unless it is [still]. [draw] receives the camera and where each point of the model falls on the screen. */
@Composable
private fun OrbitCanvas(points: List<Point3d>, view: OrbitView, modifier: Modifier,
                        background: Color = ModelFinish.PAPER.background, still: Boolean = false, draw: DrawScope.(OrbitCamera, (Point3d) -> Offset) -> Unit) {
    val bounds = remember(points) { if (points.isEmpty()) null else ModelBounds(points) }
    Canvas(
        modifier.clipToBounds().background(background)
            .semantics { contentDescription = "Modelo 3D. Arraste para girar." }
            .then(if (still) Modifier else Modifier.pointerInput(view) {
                detectTransformGestures { _, pan, scale, twist -> view.turn(pan, scale, twist) }
            })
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
internal fun PlanModelCanvas(model: PlanModel?, view: OrbitView, modifier: Modifier, showLines: Boolean,
                             finish: ModelFinish = ModelFinish.PAPER, still: Boolean = false) {
    val points = remember(model) { model?.surfaces().orEmpty().flatMap { it.corners } }
    OrbitCanvas(points, view, modifier, finish.background, still) { camera, place ->
        val path = Path().apply { fillType = PathFillType.EvenOdd }
        // The same color around a face closes the hairline that would show between two faces side by side.
        val seam = Stroke(1f, join = StrokeJoin.Round)
        val line = 1.1.dp.toPx()
        fun fill(loops: List<List<Point3d>>, material: ModelMaterial, normal: Point3d) {
            path.rewind()
            loops.forEach { loop -> path.addPolygon(loop.map(place)) }
            val color = material.color(camera.light(normal), finish)
            drawPath(path, color)
            if (material != ModelMaterial.GLASS) drawPath(path, color, style = seam)
        }
        for (storey in model?.storeys.orEmpty()) {
            storey.grounds.forEach { fill(it.holes + listOf(it.outline), ModelMaterial.FLOOR, Up) }
            for (index in storey.order.seenFrom(camera.toward)) for (surface in storey.blocks[index].surfaces) {
                if (surface.material != ModelMaterial.GLASS && !camera.faces(surface.normal)) continue
                fill(listOf(surface.corners), surface.material, surface.normal)
                if (showLines) surface.edges.forEach { (a, b) -> drawLine(finish.ink, place(a), place(b), line, StrokeCap.Round) }
            }
        }
    }
}

private val Ink = Color(0xFF234653)
private val Up = Point3d(0.0, 0.0, 1.0)

/** The colors of the model on the screen. The first one is how it opens. */
internal enum class ModelFinish(
    val label: String, val background: Color, val ink: Color,
    val floor: Color, val shade: Color, val light: Color, val cut: Color, val glass: Color
) {
    PAPER("Papel", Color(0xFFEDF1E8), Color(0xFF234653),
        floor = Color(0xFFDCCDB2), shade = Color(0xFFB4BFB0), light = Color(0xFFFBFAF4), cut = Color(0xFF4F6B5F), glass = Color(0x808FC4DA)),
    WHITE("Branco", Color(0xFFDFE3E6), Color(0xFF5B656D),
        floor = Color(0xFFF1F2F2), shade = Color(0xFFBCC3C8), light = Color(0xFFFFFFFF), cut = Color(0xFF8D979E), glass = Color(0x80B4D4E2)),
    BLUEPRINT("Azul", Color(0xFF10304F), Color(0xFFD9EAFB),
        floor = Color(0xFF1B4772), shade = Color(0xFF1F5085), light = Color(0xFF3A78B8), cut = Color(0xFFBCD9F3), glass = Color(0x807FC6F5));

    val next get() = entries[(ordinal + 1) % entries.size]
}

/** [light] goes from 0 to 1. Even in the shade a face keeps most of its color, or the rooms would look closed. */
internal fun ModelMaterial.color(light: Double, finish: ModelFinish = ModelFinish.PAPER): Color = when (this) {
    ModelMaterial.FLOOR -> finish.floor
    ModelMaterial.WALL -> lerp(finish.shade, finish.light, light.toFloat())
    ModelMaterial.CUT -> finish.cut
    ModelMaterial.GLASS -> finish.glass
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
