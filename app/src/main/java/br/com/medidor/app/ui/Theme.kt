package br.com.medidor.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// Shared palette from the approved screen references; the app keeps its own name.
private val Lime = Color(0xFFC0F565)
private val Ink = Color(0xFF17251F)

private val Light = lightColorScheme(
    primary = Lime,
    onPrimary = Ink,
    primaryContainer = Color(0xFFE8F9D0),
    onPrimaryContainer = Ink,
    secondary = Ink,
    onSecondary = Color.White,
    background = Color(0xFFF7F8F5),
    surface = Color.White,
    onSurface = Ink,
    onBackground = Ink,
    outline = Color(0xFFD9DFD6)
)

private val Dark = darkColorScheme(
    primary = Lime,
    onPrimary = Ink,
    primaryContainer = Color(0xFF34472E),
    secondary = Color(0xFFB7D6B3),
    background = Color(0xFF101C16),
    surface = Color(0xFF1B2B22),
    onSurface = Color(0xFFEAF2E6)
)

@Composable
fun MedidorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        content = content
    )
}

/** For controls inside the dark dock: the usual components, with text and lines readable over ink. */
private val Dock = Dark.copy(
    surface = Color(0xFF14251F),
    surfaceVariant = Color(0xFF26392E),
    onSurface = Color(0xFFEAF3EC),
    onSurfaceVariant = Color(0xFFC3D0C7),
    surfaceContainerHigh = Color(0xFF1D3027),
    surfaceContainerHighest = Color(0xFF26392E),
    secondaryContainer = Lime,
    onSecondaryContainer = Ink,
    outline = Color(0xFF6F8378),
    outlineVariant = Color(0xFF3B5045),
    error = Color(0xFFFFB4AB)
)

@Composable
internal fun DockTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Dock) {
        CompositionLocalProvider(LocalContentColor provides Dock.onSurface, content = content)
    }
}
