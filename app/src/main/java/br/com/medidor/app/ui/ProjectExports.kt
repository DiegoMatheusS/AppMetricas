package br.com.medidor.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.medidor.app.data.ArchitectProjectManager
import br.com.medidor.app.data.PdfReportExporter
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.ObjModelExporter
import br.com.medidor.app.domain.PlanDxf
import br.com.medidor.app.domain.ReportContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Files made from the project for other programs. Android asks where to save each one. */
@Composable
internal fun ProjectExportControls(project: ArchitectPlan, manager: ArchitectProjectManager) {
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val ready = PlanDxf.canExport(project)

    @Composable
    fun Export(label: String, file: String, type: String, write: (OutputStream) -> String) {
        val resolver = LocalContext.current.contentResolver
        val scope = rememberCoroutineScope()
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri ->
            if (uri != null && !busy) scope.launch {
                busy = true
                message = null
                message = try {
                    withContext(Dispatchers.IO) {
                        (resolver.openOutputStream(uri) ?: error("o arquivo não pôde ser criado.")).use(write)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "Não foi possível exportar: ${e.localizedMessage}"
                } finally { busy = false }
            }
        }
        SecondaryButton(enabled = ready && !busy, onClick = { save.launch(file) }) { Text(label) }
    }
    fun name() = manager.activeId().let { id -> manager.list().first { it.id == id }.name }
    fun today() = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Exportar projeto", style = MaterialTheme.typography.titleMedium)
        // The result takes the place of the explanation, because below the buttons it could be out of sight.
        Text(when {
            !ready -> "Defina a escala e desenhe as paredes para exportar."
            busy -> "Salvando arquivo…"
            else -> message ?: ("PDF para imprimir, DXF para AutoCAD e outros programas de CAD (1 unidade = 1 metro) e OBJ " +
                "para programas de 3D. As medidas são estimadas.")
        }, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Export("Planta em PDF", "medidor-planta.pdf", "application/pdf") { output ->
                val pages = PdfReportExporter.write(ReportContent.architect(name(), project, today()), output)
                "PDF salvo com $pages páginas."
            }
            Export("DXF para CAD", "medidor-planta.dxf", "application/octet-stream") { output ->
                val floors = output.writer(PlanDxf.CHARSET).use { PlanDxf.write(name(), project, today(), it) }
                "DXF salvo com $floors ${if (floors == 1) "andar" else "andares"}. " +
                    "As linhas medidas das paredes estão na camada ${PlanDxf.WALL_LINES}."
            }
            Export("Maquete 3D (OBJ)", "maquete-medidor.obj", "application/octet-stream") { output ->
                val faces = output.writer().use { ObjModelExporter.write(project, it) }
                "Maquete salva com $faces faces, em metros."
            }
        }
    }
}
