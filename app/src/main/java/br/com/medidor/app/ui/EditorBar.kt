package br.com.medidor.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.PlanSide

private val Dock = Color(0xFF14251F)
private val Tile = Color(0xFF26392E)
private val Lime = Color(0xFFC0F565)
private val OnTile = Color(0xFFEAF3EC)

/**
 * What is needed whatever tool is open: taking back the last change at the left; at the right the floors and, always in
 * the same corner, what adds one more. [pieces] opens the doors and windows.
 */
@Composable
internal fun EditorBar(
    plan: ArchitectPlan, selected: Int, onFloor: (Int) -> Unit, onAddFloor: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, history: List<MeasureAction> = emptyList(), pieces: MeasureAction? = null
) {
    BoxWithConstraints(modifier.fillMaxWidth().background(Dock).padding(horizontal = 8.dp, vertical = 5.dp)) {
        // On small screens the size of the buttons gives way before the floors do, and then what is needed the least.
        val floors = 47 * maxOf(plan.floors.size, selected + 1)
        val tight = maxWidth < (200 + 48 * history.size + floors).dp
        val shown = if (maxWidth < (140 + 41 * history.size + floors).dp) history.take(1) else history
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (tight) 5.dp else 6.dp), Alignment.CenterVertically) {
            shown.forEach { BarButton(null, it.description, false, it.icon, enabled && it.enabled, tight, it.action) }
            // The highest floors are the ones being worked on, so they stay next to the button that adds another.
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState(), reverseScrolling = true),
                Arrangement.spacedBy(5.dp, Alignment.End), Alignment.CenterVertically) {
                plan.floors.forEachIndexed { index, floor ->
                    BarButton("${index + 1}º", floor.title, index == selected, enabled = enabled) { onFloor(index) }
                }
                // A floor that only exists once its plan arrives.
                if (selected > plan.floors.lastIndex) BarButton("${selected + 1}º", "${selected + 1}º andar", true) {}
            }
            BarButton("Andar", "Adicionar andar", false, MeasureIcon.PLUS,
                enabled && maxOf(plan.floors.size, selected + 1) < ArchitectPlan.MAX_FLOORS, tight, onAddFloor)
            pieces?.let { BarButton(it.label, it.description, it.selected, it.icon, enabled && it.enabled, tight, it.action) }
        }
    }
}

@Composable
private fun BarButton(label: String?, description: String, selected: Boolean, icon: MeasureIcon? = null,
                      enabled: Boolean = true, tight: Boolean = false, onClick: () -> Unit) {
    val ink = (if (selected) Dock else if (icon != null && label != null) Lime else OnTile).copy(alpha = if (enabled) 1f else .35f)
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(11.dp), color = if (selected) Lime else Tile, contentColor = ink,
        modifier = Modifier.height(40.dp).widthIn(min = if (tight) 36.dp else 42.dp).semantics { contentDescription = description }) {
        Row(Modifier.padding(horizontal = if (tight) 6.dp else 9.dp), Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (icon != null && !(tight && label != null)) MeasurementIcon(icon, ink)
            if (label != null) Text(if (tight && icon == MeasureIcon.PLUS) "+ $label" else label, fontSize = if (tight) 12.sp else 13.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** An arrow at each side of the plan, to tell where the front of the building is. */
@Composable
internal fun BoxScope.FrontArrows(onChoose: (PlanSide) -> Unit) {
    PlanSide.entries.forEach { side ->
        val (place, description) = when (side) {
            PlanSide.RIGHT -> Alignment.CenterEnd to "Frente à direita"
            PlanSide.BOTTOM -> Alignment.BottomCenter to "Frente embaixo"
            PlanSide.LEFT -> Alignment.CenterStart to "Frente à esquerda"
            PlanSide.TOP -> Alignment.TopCenter to "Frente em cima"
        }
        Surface(onClick = { onChoose(side) }, shape = CircleShape, color = Lime, contentColor = Dock, shadowElevation = 6.dp,
            modifier = Modifier.align(place).padding(10.dp).size(54.dp).semantics { contentDescription = description }) {
            Box(contentAlignment = Alignment.Center) {
                Box(Modifier.rotate(side.degrees.toFloat())) { MeasurementIcon(MeasureIcon.FORWARD, Dock) }
            }
        }
    }
}
