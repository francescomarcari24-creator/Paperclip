package com.project.paperclip.desktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Built from the phone's default seed (Material You isn't available on Windows)
private val Light = lightColorScheme(
    primary = Color(0xFF4F5B92), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE1FF), onPrimaryContainer = Color(0xFF071652),
    secondary = Color(0xFF5A5D72), secondaryContainer = Color(0xFFDFE1F9), onSecondaryContainer = Color(0xFF171B2C),
    tertiary = Color(0xFF76546F), tertiaryContainer = Color(0xFFFFD7F4),
    background = Color(0xFFFBF8FF), surface = Color(0xFFFBF8FF),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F2FA),
    surfaceContainer = Color(0xFFEFEDF4), surfaceContainerHigh = Color(0xFFE9E7EF), surfaceContainerHighest = Color(0xFFE4E1E9),
    onSurface = Color(0xFF1B1B21), onSurfaceVariant = Color(0xFF45464F), outline = Color(0xFF767680), outlineVariant = Color(0xFFC6C5D0),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB8C4FF), onPrimary = Color(0xFF1F2C61),
    primaryContainer = Color(0xFF374379), onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = Color(0xFFC3C5DD), secondaryContainer = Color(0xFF434659), onSecondaryContainer = Color(0xFFDFE1F9),
    tertiary = Color(0xFFE5BAD9), tertiaryContainer = Color(0xFF5C3D57),
    background = Color(0xFF121318), surface = Color(0xFF121318),
    surfaceContainerLowest = Color(0xFF0D0E13), surfaceContainerLow = Color(0xFF1B1B21),
    surfaceContainer = Color(0xFF1F1F25), surfaceContainerHigh = Color(0xFF292A2F), surfaceContainerHighest = Color(0xFF34343A),
    onSurface = Color(0xFFE4E1E9), onSurfaceVariant = Color(0xFFC6C5D0), outline = Color(0xFF90909A), outlineVariant = Color(0xFF45464F),
)

/** Light or dark like Windows. */
@Composable
fun PaperclipTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
