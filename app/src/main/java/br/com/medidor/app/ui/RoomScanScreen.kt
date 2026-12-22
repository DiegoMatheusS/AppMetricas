package br.com.medidor.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.medidor.app.data.RoomScanStore
import br.com.medidor.app.data.SavedRoomScan
import br.com.medidor.app.domain.ScanText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Saved rooms, the button that starts a new scan, and the detail of the selected room.
 * [onEditPlan] opens the plan editor, after the room became a project there.
 */
@Composable
internal fun RoomScanScreen(openId: String?, onOpen: (String?) -> Unit, onEditPlan: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { RoomScanStore(context.applicationContext) }
    var scans by remember { mutableStateOf(emptyList<SavedRoomScan>()) }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(revision) {
        scans = withContext(Dispatchers.IO) { store.list() }
        if (openId != null && scans.none { it.id == openId }) onOpen(null)
    }
    val launcher = rememberScanLauncher { id -> onOpen(id); revision++ }
    val open = scans.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { onOpen(null) }
        RoomScanDetail(open, store, onChanged = { revision++ }, onClose = { onOpen(null) }, onEditPlan = onEditPlan)
        return
    }
    ScanList(
        title = "Medir um cômodo em 3D",
        description = "Marque os cantos com a mira e depois as portas e janelas. Os móveis não entram na medida.",
        action = "Escanear cômodo",
        limitMessage = "Limite de ${RoomScanStore.MAX_SCANS} cômodos atingido. Exclua um para continuar."
            .takeIf { scans.size >= RoomScanStore.MAX_SCANS },
        problem = launcher.problem,
        tips = listOf("Acenda a luz e abra as cortinas.",
            "Ande até perto de cada canto antes de marcar.",
            "Se um móvel tapar o canto do chão, mire no canto do teto, logo acima."),
        savedTitle = "Cômodos salvos",
        items = scans.map { ScanListItem(it.id, it.scan.name, ScanText.summary(it.scan.shape)) },
        onStart = { launcher.start(RoomScanActivity.intent(context)) },
        onOpen = onOpen
    )
}

@Composable
private fun RoomScanDetail(saved: SavedRoomScan, store: RoomScanStore, onChanged: () -> Unit, onClose: () -> Unit,
                           onEditPlan: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scan = saved.scan
    val room = scan.shape
    var solid by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun edit() {
        if (sending) return
        sending = true
        problem = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { ScannedRooms.newProject(context.applicationContext, scan) }
                onEditPlan()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { problem = "Não foi possível criar a planta: ${e.localizedMessage}" }
            finally { sending = false }
        }
    }
    ScanDetail(
        name = scan.name, createdAt = scan.createdAt, kind = "cômodo", feedback = problem,
        onRename = { store.rename(saved.id, it) }, onDelete = { store.delete(saved.id) },
        onChanged = onChanged, onClose = onClose,
        primaryLabel = "Editar planta", onPrimary = if (sending) null else ({ edit() })
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ScanMeasure("Área do piso", ScanText.area(room.floorArea), Modifier.weight(1f))
            ScanMeasure("Altura", ScanText.length(room.height), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !solid, onClick = { solid = false }, label = { Text("Planta") })
            FilterChip(selected = solid, onClick = { solid = true }, label = { Text("3D") })
        }
        if (solid) RoomModel(room) else RoomPlan(room)
        ScanFacts("Perímetro" to ScanText.length(room.perimeter),
            "Área das paredes" to ScanText.area(room.wallArea),
            "Volume" to ScanText.volume(room.volume),
            "Portas e janelas" to (ScanText.count(room.openings) ?: "nenhuma marcada"))
        ScanNote("Medidas estimadas. Ao voltar ao primeiro canto, a diferença foi de ${ScanText.length(scan.closingGap)}. " +
            (if (room.openings.isEmpty()) "" else "A área das paredes já desconta portas e janelas. ") +
            "“Editar planta” leva tudo para o Modo Arquiteto, onde você corrige, vê em 3D e exporta em PDF ou DXF.")
    }
}
