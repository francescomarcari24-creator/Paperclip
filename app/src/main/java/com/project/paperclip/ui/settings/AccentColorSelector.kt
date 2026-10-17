package com.project.paperclip.ui.settings

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.local.AccentColor

private val SWATCH_SIZE = 40.dp

/** Row of color circles: the system color first, then the fixed base colors. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccentColorSelector(
    selected: AccentColor,
    onSelect: (AccentColor) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hasSystemColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // The "automatic" circle previews the system color (the app's default one before Android 12)
    val systemSwatch = remember(hasSystemColors) {
        if (hasSystemColors) dynamicLightColorScheme(context).primary else Color(0xFF6650A4)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AccentColor.entries.forEach { accent ->
                ColorSwatch(
                    color = accent.seed?.let(::Color) ?: systemSwatch,
                    isAutomatic = accent == AccentColor.SYSTEM,
                    selected = accent == selected,
                    label = accent.label,
                    onClick = { onSelect(accent) }
                )
            }
        }
        Text(
            text = when {
                selected != AccentColor.SYSTEM -> "Colore: ${selected.label}"
                hasSystemColors -> "Colore: automatico, dai colori di sistema"
                else -> "Colore: automatico, quello predefinito dell'app"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp)
        )
    }
}

@Composable
private fun ColorSwatch(
    color: Color,
    isAutomatic: Boolean,
    selected: Boolean,
    label: String,
    onClick: () -> Unit
) {
    // The selected circle shrinks inside a ring, like the system wallpaper color picker
    val inset by animateDpAsState(if (selected) 5.dp else 0.dp, tween(200), label = "swatchInset")
    val iconTint = if (color.luminance() > 0.5f) Color.Black.copy(alpha = 0.75f) else Color.White
    Box(
        modifier = Modifier
            .size(SWATCH_SIZE)
            .clip(CircleShape)
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                else Modifier
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .padding(inset)
                .size(SWATCH_SIZE)
                .clip(CircleShape)
                .background(color),
            contentAlignment = Alignment.Center
        ) {
            when {
                selected -> Icon(Icons.Default.Check, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                isAutomatic -> Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
        }
    }
}
