package br.com.medidor.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanOpening
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanViewport
import br.com.medidor.app.domain.PlanViewportMath

/** Zoom and position of a plan, kept while the tool changes. */
@Stable
internal class PlanViewState {
    var viewport by mutableStateOf(PlanViewport()); private set
    private var area = IntSize.Zero

    fun resize(size: IntSize) {
        area = size
        zoom(1f)
    }

    fun zoom(factor: Float) {
        viewport = PlanViewportMath.zoom(viewport, area.width.toFloat(), area.height.toFloat(), factor)
    }

    fun move(centroid: Offset, factor: Float, pan: Offset) {
        if (area.width > 0 && area.height > 0) viewport = PlanViewportMath.change(viewport,
            area.width.toFloat(), area.height.toFloat(), centroid.x, centroid.y, factor, pan.x, pan.y)
    }

    fun reset() { viewport = PlanViewport() }
}

/**
 * The bitmap AND annotation overlay share one graphics layer. A local tap
 * passes through the layer's inverse transform, keeping point picking exact
 * regardless of zoom. Two fingers zoom and move. One finger places points and
 * drags corners; with [oneFingerPan] it also moves an enlarged plan, which is
 * only possible where the plan is not inside a scrolling page.
 */
@Composable
internal fun PlanViewer(
    bitmap: Bitmap,
    floor: PlanFloor,
    state: PlanViewState,
    modifier: Modifier = Modifier,
    pending: PlanPoint? = null,
    perspectiveCorners: List<PlanPoint> = emptyList(),
    showLines: Boolean = true,
    showMeasurements: Boolean = true,
    handles: WallHandles? = null,
    draftOpening: PlanOpening? = null,
    rooms: RoomLayer? = null,
    oneFingerPan: Boolean = false,
    onTap: (PlanTouch) -> Unit
) {
    Box(
        modifier.clipToBounds().onSizeChanged(state::resize)
            .pointerInput(state) {
                awaitEachGesture {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid != Offset.Unspecified)
                                state.move(centroid, event.calculateZoom(), event.calculatePan())
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(state, oneFingerPan) {
                if (oneFingerPan) awaitEachGesture {
                    // A corner being dragged has already claimed the touch.
                    val down = awaitFirstDown()
                    val start = awaitTouchSlopOrCancellation(down.id) { change, over ->
                        change.consume()
                        state.move(change.position, 1f, over)
                    }
                    if (start != null) drag(start.id) { change ->
                        state.move(change.position, 1f, change.positionChange())
                        change.consume()
                    }
                }
            }
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = TransformOrigin.Center
                scaleX = state.viewport.zoom
                scaleY = state.viewport.zoom
                translationX = state.viewport.panX
                translationY = state.viewport.panY
            }
        ) {
            FloorPlanCanvas(
                bitmap, floor, pending, perspectiveCorners, showLines, showMeasurements,
                state.viewport.zoom, handles, draftOpening, rooms, onTap
            )
        }
    }
}

/** Buttons for who cannot or does not want to pinch. */
@Composable
internal fun PlanZoomControls(state: PlanViewState) {
    val zoom = state.viewport.zoom
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SecondaryButton(enabled = zoom > 1.01f, onClick = { state.zoom(1 / 1.5f) }) { Text("−") }
        Text("${(zoom * 100).toInt()}%")
        SecondaryButton(enabled = zoom < 5.99f, onClick = { state.zoom(1.5f) }) { Text("+") }
        SecondaryButton(enabled = zoom > 1.01f, onClick = state::reset) { Text("Centralizar") }
    }
}

/** Plan with its own zoom buttons, for pages that scroll. */
@Composable
internal fun ZoomablePlanCanvas(
    bitmap: Bitmap,
    floor: PlanFloor,
    pending: PlanPoint? = null,
    showMeasurements: Boolean = true,
    onTap: (PlanTouch) -> Unit
) {
    val state = remember(bitmap) { PlanViewState() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlanZoomControls(state)
        PlanViewer(bitmap, floor, state, Modifier.fillMaxWidth().height(350.dp), pending,
            showMeasurements = showMeasurements, onTap = onTap)
    }
}
