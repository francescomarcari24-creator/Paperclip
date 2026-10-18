package com.project.paperclip.ui.theme

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.runtime.remember
import com.materialkolor.dynamiccolor.DynamicColor
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeFidelity
import com.project.paperclip.data.local.AccentColor
import com.project.paperclip.data.local.ThemeMode

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFD0BCFF),
    secondary = Color(0xFFCCC2DC),
    tertiary = Color(0xFFEFB8C8)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF6650a4),
    secondary = Color(0xFF625b71),
    tertiary = Color(0xFF7D5260)
)

/** Duration of the light/dark cross-fade of every theme color. */
private const val THEME_ANIM_MS = 450

@Composable
fun PaperclipTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentColor: AccentColor = AccentColor.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val seed = accentColor.seed
    val targetScheme = when {
        seed != null -> remember(seed, darkTheme) { schemeFromSeed(seed, darkTheme) }
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val colorScheme = animateColorScheme(targetScheme)

    // Status and navigation bar icons follow the app theme, not only the system one. They can't
    // fade, so they switch when the fading surface crosses mid-brightness: in step with the app
    // instead of jumping at the start of the 450 ms cross-fade
    val lightBars = colorScheme.surface.luminance() > 0.5f
    val activity = LocalActivity.current
    val view = LocalView.current
    if (!view.isInEditMode && activity != null) {
        LaunchedEffect(lightBars) {
            WindowCompat.getInsetsController(activity.window, view).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

/**
 * Full Material color scheme generated from one base color with Material's own algorithm (the
 * one Android uses for the wallpaper). Fidelity variant: the palette stays close to the chosen
 * color, so similar choices (orange / light orange, blue / light blue) remain distinct.
 */
internal fun schemeFromSeed(seed: Long, dark: Boolean): ColorScheme {
    val scheme = SchemeFidelity(Hct.fromInt(seed.toInt()), dark, 0.0)
    val colors = MaterialDynamicColors()
    fun DynamicColor.color() = Color(getArgb(scheme))
    return ColorScheme(
        primary = colors.primary().color(),
        onPrimary = colors.onPrimary().color(),
        primaryContainer = colors.primaryContainer().color(),
        onPrimaryContainer = colors.onPrimaryContainer().color(),
        inversePrimary = colors.inversePrimary().color(),
        secondary = colors.secondary().color(),
        onSecondary = colors.onSecondary().color(),
        secondaryContainer = colors.secondaryContainer().color(),
        onSecondaryContainer = colors.onSecondaryContainer().color(),
        tertiary = colors.tertiary().color(),
        onTertiary = colors.onTertiary().color(),
        tertiaryContainer = colors.tertiaryContainer().color(),
        onTertiaryContainer = colors.onTertiaryContainer().color(),
        background = colors.background().color(),
        onBackground = colors.onBackground().color(),
        surface = colors.surface().color(),
        onSurface = colors.onSurface().color(),
        surfaceVariant = colors.surfaceVariant().color(),
        onSurfaceVariant = colors.onSurfaceVariant().color(),
        surfaceTint = colors.surfaceTint().color(),
        inverseSurface = colors.inverseSurface().color(),
        inverseOnSurface = colors.inverseOnSurface().color(),
        error = colors.error().color(),
        onError = colors.onError().color(),
        errorContainer = colors.errorContainer().color(),
        onErrorContainer = colors.onErrorContainer().color(),
        outline = colors.outline().color(),
        outlineVariant = colors.outlineVariant().color(),
        scrim = colors.scrim().color(),
        surfaceBright = colors.surfaceBright().color(),
        surfaceContainer = colors.surfaceContainer().color(),
        surfaceContainerHigh = colors.surfaceContainerHigh().color(),
        surfaceContainerHighest = colors.surfaceContainerHighest().color(),
        surfaceContainerLow = colors.surfaceContainerLow().color(),
        surfaceContainerLowest = colors.surfaceContainerLowest().color(),
        surfaceDim = colors.surfaceDim().color()
    )
}

/**
 * Animates every color of the scheme towards [target], so switching between light and dark
 * fades the whole app instead of jumping. The first composition starts at the target directly.
 */
@Composable
private fun animateColorScheme(target: ColorScheme): ColorScheme {
    val spec: AnimationSpec<Color> = tween(THEME_ANIM_MS, easing = FastOutSlowInEasing)
    @Composable
    fun animate(color: Color): Color = animateColorAsState(color, spec, label = "themeColor").value

    return target.copy(
        primary = animate(target.primary),
        onPrimary = animate(target.onPrimary),
        primaryContainer = animate(target.primaryContainer),
        onPrimaryContainer = animate(target.onPrimaryContainer),
        inversePrimary = animate(target.inversePrimary),
        secondary = animate(target.secondary),
        onSecondary = animate(target.onSecondary),
        secondaryContainer = animate(target.secondaryContainer),
        onSecondaryContainer = animate(target.onSecondaryContainer),
        tertiary = animate(target.tertiary),
        onTertiary = animate(target.onTertiary),
        tertiaryContainer = animate(target.tertiaryContainer),
        onTertiaryContainer = animate(target.onTertiaryContainer),
        background = animate(target.background),
        onBackground = animate(target.onBackground),
        surface = animate(target.surface),
        onSurface = animate(target.onSurface),
        surfaceVariant = animate(target.surfaceVariant),
        onSurfaceVariant = animate(target.onSurfaceVariant),
        surfaceTint = animate(target.surfaceTint),
        inverseSurface = animate(target.inverseSurface),
        inverseOnSurface = animate(target.inverseOnSurface),
        error = animate(target.error),
        onError = animate(target.onError),
        errorContainer = animate(target.errorContainer),
        onErrorContainer = animate(target.onErrorContainer),
        outline = animate(target.outline),
        outlineVariant = animate(target.outlineVariant),
        scrim = animate(target.scrim),
        surfaceBright = animate(target.surfaceBright),
        surfaceDim = animate(target.surfaceDim),
        surfaceContainer = animate(target.surfaceContainer),
        surfaceContainerHigh = animate(target.surfaceContainerHigh),
        surfaceContainerHighest = animate(target.surfaceContainerHighest),
        surfaceContainerLow = animate(target.surfaceContainerLow),
        surfaceContainerLowest = animate(target.surfaceContainerLowest)
    )
}
