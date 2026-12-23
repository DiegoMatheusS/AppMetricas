package br.com.medidor.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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

/** The floors of the building and, always in the same corner, what adds one more. [pieces] opens the doors and windows. */
@Composable
internal fun EditorBar(
    plan: ArchitectPlan, selected: Int, onFloor: (Int) -> Unit, onAddFloor: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, pieces: MeasureAction? = null
) {
    Row(modifier.fillMaxWidth().background(Dock).padding(horizontal = 8.dp, vertical = 5.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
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
            enabled && maxOf(plan.floors.size, selected + 1) < ArchitectPlan.MAX_FLOORS, onAddFloor)
        pieces?.let { BarButton(it.label, it.description, it.selected, it.icon, enabled && it.enabled, it.action) }
    }
}

@Composable
private fun BarButton(label: String, description: String, selected: Boolean, icon: MeasureIcon? = null,
                      enabled: Boolean = true, onClick: () -> Unit) {
    val ink = (if (selected) Dock else if (icon != null) Lime else OnTile).copy(alpha = if (enabled) 1f else .35f)
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(11.dp), color = if (selected) Lime else Tile, contentColor = ink,
        modifier = Modifier.height(40.dp).widthIn(min = 42.dp).semantics { contentDescription = description }) {
        Row(Modifier.padding(horizontal = 9.dp), Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            icon?.let { MeasurementIcon(it, ink) }
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
