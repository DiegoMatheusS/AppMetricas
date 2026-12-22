package br.com.medidor.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private enum class ScannerMode(val label: String) { OBJECT("Objeto"), ROOM("Cômodo"), PHOTOS("Por fotos") }

/** Entry point of the 3D scanner: live object, live room, or an object rebuilt from photos. */
@Composable
fun ScannerCaptureScreen(onEditPlan: () -> Unit) {
    var mode by rememberSaveable { mutableStateOf(ScannerMode.OBJECT) }
    var openScan by rememberSaveable { mutableStateOf<String?>(null) }
    Column {
        if (openScan == null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScannerMode.entries.forEach { item ->
                FilterChip(selected = mode == item, onClick = { mode = item }, label = { Text(item.label) })
            }
        }
        when (mode) {
            ScannerMode.OBJECT -> ObjectScanScreen(openScan, onOpen = { openScan = it },
                onUsePhotos = { mode = ScannerMode.PHOTOS })
            ScannerMode.ROOM -> RoomScanScreen(openScan, onOpen = { openScan = it }, onEditPlan = onEditPlan)
            ScannerMode.PHOTOS -> PhotoScannerScreen()
        }
    }
}
