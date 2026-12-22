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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.Architect3dGeometry
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.ModelBounds
import br.com.medidor.app.domain.ModelFace
import br.com.medidor.app.domain.OrbitCamera
import kotlin.math.min

/**
 * Interactive orthographic 3D wall model, rendered entirely offline in Compose.
 * Drag = orbit camera, pinch = zoom. This is not AR and not a CAD/BIM model.
 */
@Composable
fun OrbitModelPreview(plan: ArchitectPlan, allFloors: Boolean, showLines: Boolean) {
    val faces = remember(plan, allFloors) { Architect3dGeometry.model(plan, allFloors) }
    MeshModelPreview(faces, showLines, "Prévia 3D do projeto. Confira a escala, as paredes e as aberturas.")
}

@Composable
internal fun MeshModelPreview(faces: List<ModelFace>, showLines: Boolean = true, caption: String? = null) {
    val view = remember { OrbitView() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Arraste para girar • use dois dedos para aproximar ou afastar")
        MeshModelCanvas(faces, view, Modifier.fillMaxWidth().height(340.dp), showLines)
        if (faces.isEmpty()) {
            Text("Desenhe e calibre pelo menos uma parede para visualizar o modelo.")
        }
        OutlinedButton(onClick = view::reset) { Text("Redefinir câmera") }
        caption?.let { Text(it) }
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

@Composable
internal fun MeshModelCanvas(faces: List<ModelFace>, view: OrbitView, modifier: Modifier, showLines: Boolean = true) {
    val bounds = remember(faces) { if (faces.isEmpty()) null else ModelBounds(faces) }
    Canvas(
        modifier.clipToBounds().background(Color(0xFFEDF1E8))
            .pointerInput(view) {
                detectTransformGestures { _, pan, scale, twist -> view.turn(pan, scale, twist) }
            }
    ) {
        if (bounds != null) {
            val camera = OrbitCamera(view.yaw.toDouble(), view.elevation.toDouble(), bounds.center)
            val scale = min(size.width, size.height) * .48 / bounds.radius.coerceAtLeast(.1) * view.zoom
            val seen = faces.map { face -> face to face.corners.map(camera::see) }
            val firstFloor = listOf(
                Color(0xFFC5D1BC), Color(0xFFA9BAA0), Color(0xFFD9E2D2),
                Color(0xFF93A58B), Color(0xFFE3EADA), Color(0xFF879C7F)
            )
            val secondFloor = listOf(
                Color(0xFF91B7A1), Color(0xFF6F9C82), Color(0xFFA3C8AF),
                Color(0xFF678D78), Color(0xFFBCD5C0), Color(0xFF587A6B)
            )
            // Painter ordering: back surfaces first for a translucent-free preview.
            seen.sortedByDescending { (_, corners) -> corners.sumOf { it.distance } / corners.size }.forEach { (face, corners) ->
                val path = Path()
                corners.forEachIndexed { i, point ->
                    val x = (size.width / 2 + point.right * scale).toFloat()
                    val y = (size.height / 2 + point.down * scale).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                val palette = if (face.floorIndex % 2 == 0) firstFloor else secondFloor
                drawPath(path, palette[face.shade % palette.size])
                if (showLines) {
                    drawPath(path, Color(0xFF234653), style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 1.15.dp.toPx()
                    ))
                }
            }
        }
    }
}
