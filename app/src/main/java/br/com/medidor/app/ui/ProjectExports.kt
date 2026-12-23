package br.com.medidor.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    fun Export(label: String, detail: String, file: String, type: String, write: (OutputStream) -> String) {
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
        ExportButton(label, detail, enabled = ready && !busy) { save.launch(file) }
    }
    fun name() = manager.activeId().let { id -> manager.list().first { it.id == id }.name }
    fun today() = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Export("Planta em PDF", "Para imprimir, em escala, com medidas e quadro de áreas", "medidor-planta.pdf", "application/pdf") { output ->
            val pages = PdfReportExporter.write(ReportContent.architect(name(), project, today()), output)
            "PDF salvo com $pages páginas."
        }
        Export("DXF para CAD", "Para AutoCAD e outros. 1 unidade = 1 metro", "medidor-planta.dxf", "application/octet-stream") { output ->
            val floors = output.writer(PlanDxf.CHARSET).use { PlanDxf.write(name(), project, today(), it) }
            "DXF salvo com $floors ${if (floors == 1) "andar" else "andares"}. " +
                "As linhas medidas das paredes estão na camada ${PlanDxf.WALL_LINES}."
        }
        Export("Maquete 3D (OBJ)", "Para programas de 3D, em metros", "maquete-medidor.obj", "application/octet-stream") { output ->
            val faces = output.writer().use { ObjModelExporter.write(project, it) }
            "Maquete salva com $faces faces, em metros."
        }
    }
}

@Composable
private fun ExportButton(label: String, detail: String, enabled: Boolean, onClick: () -> Unit) {
    val ink = Color(0xFFEAF3EC).copy(alpha = if (enabled) 1f else .35f)
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(11.dp), color = Color(0xFF26392E), contentColor = ink,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            MeasurementIcon(MeasureIcon.SAVE, ink)
            Column {
                Text(label, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(detail, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
    }
}
