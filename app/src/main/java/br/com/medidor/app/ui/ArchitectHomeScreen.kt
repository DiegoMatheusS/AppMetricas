package br.com.medidor.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.medidor.app.data.ArchitectProjectManager
import br.com.medidor.app.data.SavedProject
import br.com.medidor.app.domain.PlanModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where the architect mode starts and where the editor goes back to: every plan already saved, the open one first.
 * [onOpen] goes on with the project that is open by then, and [onNew] brings another plan without touching these.
 */
@Composable
fun ArchitectHomeScreen(onOpen: () -> Unit, onNew: () -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { ArchitectProjectManager(context.applicationContext) }
    var error by remember { mutableStateOf<String?>(null) }
    val projects by produceState<List<SavedProject>?>(null, manager) {
        value = withContext(Dispatchers.IO) { runCatching { manager.saved() } }
            .onFailure { error = "Não foi possível ler os projetos: ${it.localizedMessage}" }.getOrNull()
    }
    ArchitectHome(projects, error, onNew) { project ->
        runCatching { manager.select(project.item.id) }
            .onSuccess { onOpen() }
            .onFailure { error = it.localizedMessage ?: "Não foi possível abrir o projeto." }
    }
}

@Composable
internal fun ArchitectHome(projects: List<SavedProject>?, error: String?, onNew: () -> Unit, onOpen: (SavedProject) -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Minhas plantas", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                Text(error ?: if (projects?.isEmpty() == true) "Nenhuma planta salva ainda." else "Salvas sozinhas a cada mudança. Toque para continuar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
            items(projects.orEmpty(), key = { it.item.id }) { project ->
                if (project.active) OpenProject(project) { onOpen(project) } else OtherProject(project) { onOpen(project) }
            }
        }
        Button(onClick = onNew, shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).height(52.dp)) {
            Text("Nova planta", fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The last plan that was worked on, big enough to be recognized. */
@Composable
private fun OpenProject(project: SavedProject, onOpen: () -> Unit) {
    Surface(onClick = onOpen, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column {
            Preview(project, Modifier.fillMaxWidth().height(220.dp))
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Description(project, Modifier.weight(1f))
                Text("Continuar", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
    }
}

@Composable
private fun OtherProject(project: SavedProject, onOpen: () -> Unit) {
    Surface(onClick = onOpen, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Preview(project, Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)))
            Description(project, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Description(project: SavedProject, modifier: Modifier) {
    val floors = project.plan.floors.size
    Column(modifier) {
        Text(project.item.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface)
        Text(when {
            !project.intact -> "Parte do projeto não pôde ser lida"
            project.plan.floors.all { it.walls.isEmpty() } -> "Planta ainda sem paredes"
            else -> if (floors == 1) "1 andar" else "$floors andares"
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The model standing still, so that every touch is for the card. */
@Composable
private fun Preview(project: SavedProject, modifier: Modifier) {
    val view = remember { OrbitView() }
    Box(modifier.background(ModelFinish.PAPER.background).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        if (PlanModel.exists(project.plan)) PlanModelCanvas(rememberPlanModel(project.plan, allFloors = true), view, Modifier.fillMaxSize(),
            showLines = true, still = true)
        else Box(Modifier.padding(8.dp)) { Text("Sem 3D", color = ModelFinish.PAPER.ink, textAlign = TextAlign.Center) }
    }
}
