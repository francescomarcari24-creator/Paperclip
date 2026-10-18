package com.project.paperclip.wear.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme
import com.materialkolor.dynamiccolor.DynamicColor
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeFidelity
import com.project.paperclip.wear.WearAccent

/** Wear's default primary, the seed of "Automatico" when the watch has no system colors. */
private const val DEFAULT_SEED = 0xFFA8C7FA

/**
 * The app's theme on the watch: dark or light, with the chosen color. "Automatico" follows the
 * watch's system colors when it has them. Fixed colors are expanded into a full palette with
 * Material's algorithm, as the phone app does.
 */
@Composable
fun PaperclipWearTheme(darkTheme: Boolean, accent: WearAccent, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme = remember(darkTheme, accent) { buildColorScheme(context, darkTheme, accent) }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

internal fun buildColorScheme(context: Context, dark: Boolean, accent: WearAccent): ColorScheme {
    val systemScheme = if (accent == WearAccent.SYSTEM) dynamicColorScheme(context) else null
    // The system dark scheme is used as it is; light themes are generated from its primary color
    if (systemScheme != null && dark) return systemScheme
    val seed = accent.seed ?: systemScheme?.primary?.toArgb()?.toLong() ?: DEFAULT_SEED
    return schemeFromSeed(seed, dark)
}

private fun schemeFromSeed(seed: Long, dark: Boolean): ColorScheme {
    val scheme = SchemeFidelity(Hct.fromInt(seed.toInt()), dark, 0.0)
    val colors = MaterialDynamicColors()
    fun DynamicColor.color() = Color(getArgb(scheme))
    return ColorScheme(
        primary = colors.primary().color(),
        primaryDim = colors.primaryFixedDim().color(),
        primaryContainer = colors.primaryContainer().color(),
        onPrimary = colors.onPrimary().color(),
        onPrimaryContainer = colors.onPrimaryContainer().color(),
        secondary = colors.secondary().color(),
        secondaryDim = colors.secondaryFixedDim().color(),
        secondaryContainer = colors.secondaryContainer().color(),
        onSecondary = colors.onSecondary().color(),
        onSecondaryContainer = colors.onSecondaryContainer().color(),
        tertiary = colors.tertiary().color(),
        tertiaryDim = colors.tertiaryFixedDim().color(),
        tertiaryContainer = colors.tertiaryContainer().color(),
        onTertiary = colors.onTertiary().color(),
        onTertiaryContainer = colors.onTertiaryContainer().color(),
        surfaceContainerLow = colors.surfaceContainerLow().color(),
        surfaceContainer = colors.surfaceContainer().color(),
        surfaceContainerHigh = colors.surfaceContainerHigh().color(),
        onSurface = colors.onSurface().color(),
        onSurfaceVariant = colors.onSurfaceVariant().color(),
        outline = colors.outline().color(),
        outlineVariant = colors.outlineVariant().color(),
        // Pure black in the dark theme: OLED pixels stay off, as in every Wear OS app
        background = if (dark) Color.Black else colors.background().color(),
        onBackground = colors.onBackground().color(),
        error = colors.error().color(),
        errorDim = colors.error().color(),
        errorContainer = colors.errorContainer().color(),
        onError = colors.onError().color(),
        onErrorContainer = colors.onErrorContainer().color()
    )
}
