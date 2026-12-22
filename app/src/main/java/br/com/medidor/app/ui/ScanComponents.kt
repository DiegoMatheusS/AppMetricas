package br.com.medidor.app.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Look and behaviour shared by the saved scans of objects and rooms. */
internal val ScanCardShape = RoundedCornerShape(18.dp)

internal data class ScanListItem(val id: String, val name: String, val summary: String)

internal class ScanLauncher(val problem: String?, val start: (Intent) -> Unit)

/** Opens a [LiveScanActivity] and gives back the id of the new scan, or what the device lacks. */
@Composable
internal fun rememberScanLauncher(onSaved: (String) -> Unit): ScanLauncher {
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    val saved by rememberUpdatedState(onSaved)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        problem = result.data?.getStringExtra(LiveScanActivity.EXTRA_PROBLEM)
        if (result.resultCode == Activity.RESULT_OK)
            result.data?.getStringExtra(LiveScanActivity.EXTRA_SCAN_ID)?.let { saved(it) }
    }
    return ScanLauncher(problem) { launcher.launch(it) }
}

@Composable
internal fun ScanList(
    title: String, description: String, action: String,
    limitMessage: String?, problem: String?,
    tips: List<String>, savedTitle: String, items: List<ScanListItem>,
    onStart: () -> Unit, onOpen: (String) -> Unit,
    alternative: String? = null, onAlternative: () -> Unit = {}
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(shape = ScanCardShape, colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(description)
                Button(onClick = onStart, enabled = limitMessage == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(action) }
                limitMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        problem?.let { message ->
            Card(shape = ScanCardShape) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(message)
                    alternative?.let { label ->
                        TextButton(onClick = onAlternative) { Text(label, color = MaterialTheme.colorScheme.onSurface) }
                    }
                }
            }
        }
        if (items.isEmpty()) {
            Text("Para uma boa medida", style = MaterialTheme.typography.titleMedium)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tips.forEach { tip ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(tip, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            Text(savedTitle, style = MaterialTheme.typography.titleMedium)
            items.forEach { ScanRow(it) { onOpen(it.id) } }
        }
    }
}

@Composable
private fun ScanRow(item: ScanListItem, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clip(ScanCardShape).clickable(onClick = onClick), shape = ScanCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.summary, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Abrir", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * One saved scan: name and [content] scroll, while the main actions stay fixed at the bottom.
 * [kind] is a masculine noun used in the texts. [onRename] and [onDelete] run in the background.
 */
@Composable
internal fun ScanDetail(
    name: String, createdAt: Long, kind: String, feedback: String?,
    onRename: (String) -> Unit, onDelete: () -> Unit,
    onChanged: () -> Unit, onClose: () -> Unit,
    primaryLabel: String? = null, onPrimary: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    fun change(problem: String, after: () -> Unit = {}, action: () -> Unit) {
        failure = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                onChanged()
                after()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { failure = "$problem: ${e.localizedMessage}" }
        }
    }
    if (renaming) RenameDialog(name, kind, onDismiss = { renaming = false }) { value ->
        renaming = false
        change("Não foi possível renomear") { onRename(value) }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Excluir este $kind?") },
        text = { Text("As medidas e o modelo 3D serão apagados do aparelho.") },
        confirmButton = { TextButton(onClick = {
            deleting = false
            change("Não foi possível excluir", after = onClose, action = onDelete)
        }) { Text("Excluir", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleting = false }) {
            Text("Cancelar", color = MaterialTheme.colorScheme.onSurface)
        } }
    )
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                ScanNote(remember(createdAt) {
                    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR")).format(Date(createdAt))
                })
            }
            content()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(onClick = { renaming = true }, modifier = Modifier.weight(1f)) { Text("Renomear") }
                SecondaryButton(onClick = { deleting = true }, modifier = Modifier.weight(1f)) {
                    Text("Excluir", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (failure ?: feedback)?.let { Text(it, fontWeight = FontWeight.Medium) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Ver todos") }
                primaryLabel?.let { label ->
                    Button(enabled = onPrimary != null, onClick = { failure = null; onPrimary?.invoke() },
                        modifier = Modifier.weight(1.4f).heightIn(min = 52.dp)) { Text(label) }
                }
            }
        }
    }
}

@Composable
internal fun ScanMeasure(label: String, value: String, modifier: Modifier) {
    Card(modifier, shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** Secondary measures, one per line, with the values aligned on the right. */
@Composable
internal fun ScanFacts(vararg facts: Pair<String, String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        facts.forEach { (label, value) ->
            Row(Modifier.fillMaxWidth()) {
                Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun ScanNote(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun RenameDialog(current: String, kind: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renomear $kind") },
        text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text("Nome") }) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name) }) {
            Text("Salvar", color = MaterialTheme.colorScheme.onSurface)
        } },
        dismissButton = { TextButton(onClick = onDismiss) {
            Text("Cancelar", color = MaterialTheme.colorScheme.onSurface)
        } }
    )
}
