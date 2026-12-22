package br.com.medidor.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.data.UnreadableCopies
import br.com.medidor.app.domain.ArchitectPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shown before anything is changed; saving keeps a copy of the original text. */
@Composable
internal fun UnreadableProjectWarning(storage: ArchitectPlanStore, project: ArchitectPlan) {
    val intact = remember(storage, project) { storage.isIntact() }
    if (!intact) Text("Parte do projeto salvo não pôde ser lida. Antes da próxima alteração, o app guarda " +
        "uma cópia dos dados originais, que pode ser exportada no Editor, em Backup e exportação.",
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

/** Appears only when a damaged project was kept, so that it can be saved elsewhere or removed. */
@Composable
internal fun UnreadableCopyControls(project: ArchitectPlan, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val copies = remember(context) { UnreadableCopies(context.applicationContext) }
    var changes by remember { mutableIntStateOf(0) }
    var confirmRemoval by remember { mutableStateOf(false) }
    val kept = remember(copies, project, changes) { copies.list(UnreadableCopies.PROJECT) }
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            onMessage(try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: error("Não foi possível criar o arquivo.")
                    output.bufferedWriter().use { it.write(kept.joinToString("\n\n")) }
                }
                "Cópia dos dados originais exportada."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Falha ao exportar a cópia: ${e.localizedMessage}"
            })
        }
    }
    if (confirmRemoval) AlertDialog(
        onDismissRequest = { confirmRemoval = false },
        title = { Text("Apagar a cópia guardada?") },
        text = { Text("Ela contém os dados originais do projeto que não pôde ser lido. Esta ação não pode ser desfeita.") },
        confirmButton = {
            TextButton(onClick = {
                confirmRemoval = false
                try {
                    copies.clear(UnreadableCopies.PROJECT)
                    changes++
                    onMessage("Cópia apagada.")
                } catch (e: Exception) {
                    onMessage("Não foi possível apagar a cópia: ${e.localizedMessage}")
                }
            }) { Text("Apagar") }
        },
        dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text("Cancelar") } }
    )
    if (kept.isEmpty()) return
    Text("Há uma cópia de um projeto que não pôde ser lido por completo. Exporte-a para tentar recuperar os dados.",
        style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { export.launch("medidor-copia-do-projeto.txt") }) { Text("Exportar cópia") }
        OutlinedButton(onClick = { confirmRemoval = true }) { Text("Apagar cópia") }
    }
}
