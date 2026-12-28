package br.com.medidor.app.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.com.medidor.app.domain.PlanPhoto
import br.com.medidor.app.domain.PlanRecognition
import br.com.medidor.app.domain.PlanTool
import br.com.medidor.app.vision.PlanImageRecognition
import br.com.medidor.app.vision.PlanNetwork
import br.com.medidor.app.vision.PlanTextReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One touch from the image of a plan to its model: finds walls, doors and windows, and opens the 3D. */
@Stable
internal class PlanAnalysis(private val scope: CoroutineScope, private val read: (Bitmap) -> PlanPhoto) {
    var busy by mutableStateOf(false); private set

    fun start(editor: PlanEditorState, bitmap: Bitmap) {
        if (busy) return
        busy = true
        editor.open(PlanTool.RECOGNIZE)
        val floor = editor.floor
        scope.launch {
            try {
                val photo = withContext(Dispatchers.Default) { read(bitmap) }
                val found = PlanRecognition.apply(floor, photo)
                // Meanwhile another floor or project may have been opened.
                if (editor.floor != floor) return@launch
                if (found == null) editor.message = NOTHING_FOUND
                else if (editor.edit(found)) {
                    editor.openPlan(then = PlanTool.MODEL)
                    // Over another floor, where it landed and its size come first.
                    if (editor.floorIndex == 0 || editor.message == null) editor.message = PlanRecognition.summary(found, photo.coloured,
                        written = !found.scaleEstimated && (floor.scaleEstimated || !floor.calibrated))
                    else if (photo.coloured) editor.message += " A planta é colorida: confira as paredes."
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { editor.message = "Não foi possível analisar a planta: ${e.localizedMessage}" }
            finally { busy = false }
        }
    }

    private companion object {
        const val NOTHING_FOUND = "Não encontrei paredes nesta imagem. Use uma planta em preto e branco, de perto e " +
            "por inteiro, ou desenhe as paredes."
    }
}

@Composable
internal fun rememberPlanAnalysis(): PlanAnalysis {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(scope) { PlanAnalysis(scope) { readPlan(context, it) } }
}

private fun readPlan(context: Context, bitmap: Bitmap) = PlanNetwork(context).use { network ->
    PlanImageRecognition(network) { photo -> PlanTextReader(context.assets).read(photo) }.read(bitmap)
}

/** Shown over the plan, because the few seconds of the analysis have nothing else to look at. */
@Composable
internal fun PlanAnalysisProgress(modifier: Modifier = Modifier) {
    Column(modifier.background(Color(0xE614251F), RoundedCornerShape(16.dp)).padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Text("Lendo as paredes, portas, janelas e medidas…", color = Color.White, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun PlanAnalysisPanel(editor: PlanEditorState, analysis: PlanAnalysis, bitmap: Bitmap) {
    var confirm by remember { mutableStateOf(false) }
    val again = editor.floor.walls.isNotEmpty()
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Analisar de novo?") },
        text = { Text("As paredes, portas e janelas deste andar serão trocadas pelas que o app encontrar na imagem.") },
        confirmButton = { TextButton(onClick = { confirm = false; analysis.start(editor, bitmap) }) { Text("Analisar e trocar") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } }
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !analysis.busy, onClick = { if (again) confirm = true else analysis.start(editor, bitmap) },
            shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Text(if (analysis.busy) "Analisando…" else if (again) "Analisar de novo" else "Analisar planta", fontWeight = FontWeight.SemiBold)
        }
        if (!again) SecondaryButton(enabled = !analysis.busy, onClick = { editor.open(PlanTool.DRAW) },
            modifier = Modifier.fillMaxWidth()) { Text("Desenhar eu mesmo") }
    }
}
