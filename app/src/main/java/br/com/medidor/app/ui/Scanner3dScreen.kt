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

/** Entry point of the 3D scanner: live capture with real size, or the photo reconstruction. */
@Composable
fun ScannerCaptureScreen() {
    var photos by rememberSaveable { mutableStateOf(false) }
    var openScan by rememberSaveable { mutableStateOf<String?>(null) }
    Column {
        if (openScan == null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !photos, onClick = { photos = false }, label = { Text("Ao vivo") })
            FilterChip(selected = photos, onClick = { photos = true }, label = { Text("Por fotos") })
        }
        if (photos) PhotoScannerScreen()
        else ObjectScanScreen(openScan, onOpen = { openScan = it }, onUsePhotos = { photos = true })
    }
}
