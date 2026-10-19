package com.project.paperclip.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Colors of the snackbar's icon: those of the swipe that caused it, or the app's. */
enum class SnackbarTone { NEUTRAL, DELETE, ARCHIVE }

/**
 * What [AppSnackbar] shows. With an action, it stays [countdownMs] (shown as a shrinking bar)
 * instead of the system's timing, so the bar and the snackbar end together.
 */
class AppSnackbarVisuals(
    override val message: String,
    override val actionLabel: String? = null,
    val icon: ImageVector? = null,
    val tone: SnackbarTone = SnackbarTone.NEUTRAL,
    val countdownMs: Long = UNDO_MS
) : SnackbarVisuals {
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = if (actionLabel != null) SnackbarDuration.Indefinite else SnackbarDuration.Short

    companion object {
        /** Time to undo a swipe. */
        const val UNDO_MS = 5000L
    }
}

/** Shows [visuals]; one with an action is dismissed after its countdown. */
suspend fun SnackbarHostState.showAppSnackbar(visuals: AppSnackbarVisuals): SnackbarResult = coroutineScope {
    val timeout = if (visuals.actionLabel != null) {
        launch {
            delay(visuals.countdownMs)
            currentSnackbarData?.takeIf { it.visuals === visuals }?.dismiss()
        }
    } else null
    showSnackbar(visuals).also { timeout?.cancel() }
}

/**
 * The app's snackbar: a rounded card like the feed's, an icon in the colors of the action, the
 * action in the app's color and, when it can be undone, the time left as a thin bar.
 */
@Composable
fun AppSnackbar(data: SnackbarData) {
    val visuals = data.visuals as? AppSnackbarVisuals ?: AppSnackbarVisuals(data.visuals.message, data.visuals.actionLabel)
    val colors = MaterialTheme.colorScheme
    val (badge, onBadge) = when (visuals.tone) {
        SnackbarTone.DELETE -> colors.errorContainer to colors.onErrorContainer
        SnackbarTone.ARCHIVE -> colors.tertiaryContainer to colors.onTertiaryContainer
        SnackbarTone.NEUTRAL -> colors.primaryContainer to colors.onPrimaryContainer
    }
    val remaining = remember(data) { Animatable(1f) }
    if (visuals.actionLabel != null) {
        LaunchedEffect(data) {
            remaining.animateTo(0f, tween(visuals.countdownMs.toInt(), easing = LinearEasing))
        }
    }

    Surface(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .widthIn(max = 560.dp)
            .fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp
    ) {
        Column {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                visuals.icon?.let { icon ->
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(badge),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = onBadge, modifier = Modifier.size(20.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Text(
                    text = visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp)
                )
                visuals.actionLabel?.let { label ->
                    TextButton(onClick = data::performAction) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(label)
                    }
                }
            }
            if (visuals.actionLabel != null) {
                LinearProgressIndicator(
                    progress = { remaining.value },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = colors.primary,
                    trackColor = Color.Transparent,
                    strokeCap = StrokeCap.Butt,
                    drawStopIndicator = {}
                )
            }
        }
    }
}
