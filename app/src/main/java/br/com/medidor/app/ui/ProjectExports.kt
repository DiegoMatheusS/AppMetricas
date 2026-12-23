package br.com.medidor.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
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
internal fun ProjectExportControls(project: ArchitectPlan, manager: ArchitectProjectManager, onMessage: (String?) -> Unit) {
    var busy by remember { mutableStateOf(false) }
    val ready = PlanDxf.canExport(project)

    @Composable
    fun export(label: String, description: String, file: String, type: String, write: (OutputStream) -> String): MeasureAction {
        val resolver = LocalContext.current.contentResolver
        val scope = rememberCoroutineScope()
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri ->
            if (uri != null && !busy) scope.launch {
                busy = true
                onMessage("Salvando arquivo…")
                val result = try {
                    withContext(Dispatchers.IO) {
                        (resolver.openOutputStream(uri) ?: error("o arquivo não pôde ser criado.")).use(write)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "Não foi possível exportar: ${e.localizedMessage}"
                } finally { busy = false }
                onMessage(result)
            }
        }
        return MeasureAction(label, description, MeasureIcon.SAVE, enabled = ready && !busy) { save.launch(file) }
    }
    fun name() = manager.activeId().let { id -> manager.list().first { it.id == id }.name }
    fun today() = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))

    MeasurementToolRow(listOf(
        export("PDF", "Planta em PDF", "medidor-planta.pdf", "application/pdf") { output ->
            val pages = PdfReportExporter.write(ReportContent.architect(name(), project, today()), output)
            "PDF salvo com $pages páginas."
        },
        export("CAD (DXF)", "DXF para CAD", "medidor-planta.dxf", "application/octet-stream") { output ->
            val floors = output.writer(PlanDxf.CHARSET).use { PlanDxf.write(name(), project, today(), it) }
            "DXF salvo com $floors ${if (floors == 1) "andar" else "andares"}. " +
                "As linhas medidas das paredes estão na camada ${PlanDxf.WALL_LINES}."
        },
        export("3D (OBJ)", "Maquete 3D (OBJ)", "maquete-medidor.obj", "application/octet-stream") { output ->
            val faces = output.writer().use { ObjModelExporter.write(project, it) }
            "Maquete salva com $faces faces, em metros."
        }
    ), columns = 3)
}
