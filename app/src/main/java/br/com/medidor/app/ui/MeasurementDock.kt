package br.com.medidor.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import br.com.medidor.app.data.MeasurementPreferences
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class MeasureIcon { BACK, FORWARD, RULER, AREA, AUTO, PHOTO, MORE, POINT, GALLERY, OBJECT, UNDO, RESET, SAVE, EDGES, SCALE, HELP, PLAN, MODEL, EDIT, MOVE, DOOR, REDO, DELETE, SWAP, DONE, PLUS, MINUS, TURN, FLIP, WINDOW, HEIGHT, PALETTE, FLOORS }

internal data class MeasureAction(
    val label: String,
    val description: String = label,
    val icon: MeasureIcon? = null,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val action: () -> Unit
)

/**
 * Opaque, content-sized panel: camera pixels never sit behind the instructions.
 * The tool buttons can be hidden so the viewfinder takes most of the screen; the
 * choice is remembered between camera screens and app launches. [collapsedAction]
 * keeps the main action of the screen within reach while the buttons are hidden.
 * [needsControls] shows them for a step that cannot go on without them, such as typing a number;
 * afterwards the choice of the person applies again.
 */
@Composable
internal fun MeasurementDock(
    title: String,
    message: String?,
    modifier: Modifier = Modifier,
    collapsedAction: (@Composable () -> Unit)? = null,
    needsControls: Boolean = false,
    /** The room for the name of the button that shows the others is given to [collapsedAction]. */
    shortToggle: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    val preferences = remember(context) { MeasurementPreferences(context.applicationContext) }
    var collapsed by remember(needsControls) {
        mutableStateOf(!needsControls && runCatching { preferences.controlsCollapsed }.getOrDefault(true))
    }
    Column(modifier.fillMaxWidth().clipToBounds()
        .background(Color(0xFF14251F), RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
        .padding(horizontal = 10.dp, vertical = if (collapsed) 6.dp else 10.dp)
        .semantics { contentDescription = "Controles inferiores de medição" },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints {
            // Without the word on it, the toggle leaves the title enough room on small screens.
            val compact = collapsed && collapsedAction != null && (shortToggle || maxWidth < 340.dp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
                    if (collapsed && collapsedAction == null) ShortMessage(message)
                }
                if (collapsed && collapsedAction != null) {
                    collapsedAction()
                    Spacer(Modifier.width(8.dp))
                }
                ControlsToggle(collapsed, showLabel = !compact) {
                    collapsed = !collapsed
                    runCatching { preferences.controlsCollapsed = collapsed }
                }
            }
        }
        // Beside the buttons there would be no room to read it. The height is fixed so that the view above does not move.
        if (collapsed && collapsedAction != null) ShortMessage(message, minLines = 2)
        if (!collapsed) {
            val messageHeight = with(LocalDensity.current) { 54.sp.toDp() } + 6.dp
            Box(Modifier.fillMaxWidth().heightIn(min = messageHeight)) {
                if (!message.isNullOrBlank()) Text(message, color = Color.White.copy(alpha = .9f),
                    fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
            }
            content()
        }
    }
}

@Composable
private fun ShortMessage(message: String?, minLines: Int = 1) {
    if (!message.isNullOrBlank()) Text(message, color = Color.White.copy(alpha = .85f), fontSize = 12.sp,
        lineHeight = 16.sp, minLines = minLines, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ControlsToggle(collapsed: Boolean, showLabel: Boolean, onToggle: () -> Unit) {
    Surface(onClick = onToggle,
        modifier = Modifier.height(40.dp).semantics {
            contentDescription = "Alternar botões de medição"
        },
        shape = RoundedCornerShape(20.dp), color = Color(0xFF26392E), contentColor = Color(0xFFC0F565)) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.size(14.dp)) {
                val up = collapsed
                val top = if (up) size.height * .3f else size.height * .7f
                val bottom = if (up) size.height * .7f else size.height * .3f
                val stroke = 2.dp.toPx()
                drawLine(Color(0xFFC0F565), Offset(0f, bottom), Offset(size.width / 2, top), stroke, StrokeCap.Round)
                drawLine(Color(0xFFC0F565), Offset(size.width / 2, top), Offset(size.width, bottom), stroke, StrokeCap.Round)
            }
            if (showLabel) Text(if (collapsed) "Botões" else "Esconder", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Buttons that stay within reach while the others are hidden, always in the same place. */
@Composable
internal fun MeasurementQuickActions(actions: List<MeasureAction>) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        actions.forEach { ToolButton(it, Modifier.size(width = 58.dp, height = 46.dp)) }
    }
}

@Composable
internal fun MeasurementToolRow(actions: List<MeasureAction>, columns: Int = 6) {
    require(actions.size <= columns)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(columns) { index ->
            val item = actions.getOrNull(index)
            if (item == null) Spacer(Modifier.weight(1f).height(54.dp))
            else ToolButton(item, Modifier.weight(1f).height(54.dp))
        }
    }
}

@Composable
private fun ToolButton(item: MeasureAction, modifier: Modifier) {
    val ink = if (item.selected) Color(0xFF14251F) else Color(0xFFEAF3EC)
    Surface(onClick = item.action, enabled = item.enabled,
        modifier = modifier.semantics { contentDescription = item.description },
        shape = RoundedCornerShape(11.dp),
        color = if (item.selected) Color(0xFFC0F565) else Color(0xFF26392E),
        contentColor = if (item.enabled) ink else ink.copy(alpha = .35f)) {
        Column(Modifier.fillMaxSize().padding(2.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            item.icon?.let { MeasurementIcon(it, if (item.enabled) ink else ink.copy(alpha = .35f)) }
            // Seven buttons in a row are narrow on small phones: the letters get smaller before the word is cut.
            var size by remember(item.label) { mutableStateOf(if (item.icon == null) 15f else 10f) }
            Text(item.label, fontSize = size.sp, lineHeight = if (item.icon == null) 19.sp else 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (it.hasVisualOverflow && size > 8f) size -= .5f })
        }
    }
}

@Composable
internal fun MeasurementIcon(icon: MeasureIcon, color: Color) {
    Canvas(Modifier.size(21.dp)) {
        val unit = size.width/24f
        fun line(x: Float,y: Float,x2: Float,y2: Float) =
            drawLine(color,Offset(x*unit,y*unit),Offset(x2*unit,y2*unit),1.7f*unit,StrokeCap.Round)
        fun box(x: Float,y: Float,w: Float,h: Float) =
            drawRect(color,Offset(x*unit,y*unit),Size(w*unit,h*unit),style = Stroke(1.7f*unit))
        when (icon) {
            MeasureIcon.BACK -> { line(15f,5f,8f,12f); line(8f,12f,15f,19f) }
            MeasureIcon.FORWARD -> { line(4f,12f,20f,12f); line(20f,12f,13f,5f); line(20f,12f,13f,19f) }
            MeasureIcon.RULER -> { box(3f,7f,18f,10f); listOf(7f,11f,15f).forEach { line(it,7f,it,11f) } }
            MeasureIcon.AREA, MeasureIcon.OBJECT -> { box(4f,4f,16f,16f); if (icon == MeasureIcon.AREA) line(4f,20f,20f,4f) }
            MeasureIcon.AUTO, MeasureIcon.EDGES -> {
                listOf(4f to 4f,20f to 4f,4f to 20f,20f to 20f).forEach { (x,y) ->
                    line(x,y,x+if (x<12) 4 else -4,y); line(x,y,x,y+if (y<12) 4 else -4)
                }
                if (icon == MeasureIcon.AUTO) { line(12f,8f,12f,16f); line(8f,12f,16f,12f) }
            }
            MeasureIcon.PHOTO -> { box(3f,6f,18f,14f); box(8f,3f,8f,3f); drawCircle(color,4*unit,Offset(12*unit,13*unit),style=Stroke(1.7f*unit)) }
            MeasureIcon.GALLERY -> { box(3f,4f,18f,16f); line(4f,18f,10f,11f); line(10f,11f,15f,16f); line(15f,16f,19f,12f) }
            MeasureIcon.MORE -> listOf(5f,12f,19f).forEach { drawCircle(color,1.7f*unit,Offset(it*unit,12*unit)) }
            MeasureIcon.POINT -> { drawCircle(color,6*unit,Offset(12*unit,12*unit),style=Stroke(1.7f*unit)); drawCircle(color,2*unit,Offset(12*unit,12*unit)) }
            MeasureIcon.UNDO, MeasureIcon.RESET -> {
                val path = Path().apply { moveTo(6*unit,8*unit); cubicTo(23*unit,2*unit,25*unit,23*unit,8*unit,19*unit) }
                drawPath(path,color,style=Stroke(1.7f*unit)); line(6f,8f,6f,3f); line(6f,8f,11f,9f)
            }
            MeasureIcon.SAVE -> { box(4f,3f,16f,18f); box(8f,3f,8f,6f); box(8f,14f,8f,7f) }
            MeasureIcon.SCALE -> { line(4f,18f,20f,6f); line(4f,14f,4f,20f); line(20f,4f,20f,10f); line(7f,17f,9f,20f); line(12f,13f,14f,16f) }
            MeasureIcon.PLAN -> { box(3f,4f,18f,16f); line(11f,4f,11f,10f); line(11f,14f,11f,20f); line(11f,14f,21f,14f) }
            MeasureIcon.MODEL -> {
                line(12f,3f,20f,7f); line(20f,7f,12f,11f); line(12f,11f,4f,7f); line(4f,7f,12f,3f)
                line(4f,7f,4f,17f); line(12f,11f,12f,21f); line(20f,7f,20f,17f)
                line(4f,17f,12f,21f); line(12f,21f,20f,17f)
            }
            MeasureIcon.EDIT -> {
                line(4f,20f,5f,15f); line(5f,15f,16f,4f); line(16f,4f,20f,8f); line(20f,8f,9f,19f); line(9f,19f,4f,20f)
            }
            MeasureIcon.MOVE -> {
                line(12f,3f,12f,21f); line(3f,12f,21f,12f)
                line(12f,3f,9f,6f); line(12f,3f,15f,6f); line(12f,21f,9f,18f); line(12f,21f,15f,18f)
                line(3f,12f,6f,9f); line(3f,12f,6f,15f); line(21f,12f,18f,9f); line(21f,12f,18f,15f)
            }
            MeasureIcon.DOOR -> { box(6f,3f,12f,18f); line(3f,21f,21f,21f); drawCircle(color,1.3f*unit,Offset(15*unit,12.5f*unit)) }
            MeasureIcon.REDO -> {
                val path = Path().apply { moveTo(18*unit,8*unit); cubicTo(1*unit,2*unit,-1*unit,23*unit,16*unit,19*unit) }
                drawPath(path,color,style=Stroke(1.7f*unit)); line(18f,8f,18f,3f); line(18f,8f,13f,9f)
            }
            MeasureIcon.DELETE -> {
                line(4f,7f,20f,7f); line(9f,7f,9f,4f); line(9f,4f,15f,4f); line(15f,4f,15f,7f)
                line(6f,7f,7f,21f); line(7f,21f,17f,21f); line(17f,21f,18f,7f); line(10f,11f,10f,17f); line(14f,11f,14f,17f)
            }
            MeasureIcon.SWAP -> {
                line(4f,8f,20f,8f); line(20f,8f,16f,4f); line(20f,8f,16f,12f)
                line(20f,17f,4f,17f); line(4f,17f,8f,13f); line(4f,17f,8f,21f)
            }
            MeasureIcon.PLUS -> { line(12f,5f,12f,19f); line(5f,12f,19f,12f) }
            MeasureIcon.MINUS -> line(5f,12f,19f,12f)
            MeasureIcon.TURN -> {
                drawArc(color,-60f,300f,false,Offset(4*unit,4*unit),Size(16*unit,16*unit),style=Stroke(1.7f*unit,cap=StrokeCap.Round))
                line(16f,5.1f,16f,1f); line(16f,5.1f,11.9f,5.1f)
            }
            MeasureIcon.FLIP -> {
                line(3f,12f,21f,12f); line(12f,9f,12f,3f); line(12f,3f,9f,6f); line(12f,3f,15f,6f)
                line(12f,15f,12f,21f); line(12f,21f,9f,18f); line(12f,21f,15f,18f)
            }
            MeasureIcon.HEIGHT -> { line(5f,4f,19f,4f); line(5f,20f,19f,20f); line(12f,7f,12f,17f); line(12f,7f,9f,10f); line(12f,7f,15f,10f)
                line(12f,17f,9f,14f); line(12f,17f,15f,14f) }
            MeasureIcon.PALETTE -> { listOf(8f to 9f, 16f to 9f, 12f to 15.5f).forEach { (x, y) -> drawCircle(color,5.2f*unit,Offset(x*unit,y*unit),style=Stroke(1.7f*unit)) } }
            MeasureIcon.FLOORS -> listOf(6f, 11f, 16f).forEach { y -> line(3f,y,12f,y+4); line(12f,y+4,21f,y); if (y == 6f) { line(3f,y,12f,y-4); line(12f,y-4,21f,y) } }
            MeasureIcon.WINDOW -> { box(4f,4f,16f,16f); line(12f,4f,12f,20f); line(4f,12f,20f,12f) }
            MeasureIcon.DONE -> { line(4f,13f,10f,19f); line(10f,19f,20f,6f) }
            MeasureIcon.HELP -> { drawCircle(color,9*unit,Offset(12*unit,12*unit),style=Stroke(1.7f*unit)); line(12f,11f,12f,17f); drawCircle(color,unit,Offset(12*unit,7*unit)) }
        }
    }
}
