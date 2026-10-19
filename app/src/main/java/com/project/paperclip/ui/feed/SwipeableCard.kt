package com.project.paperclip.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A feed card that can be swiped away: towards the end (right) to the trash, towards the start
 * (left) to the archive. The caller offers to undo (snackbar). [enabled] false during selection.
 */
@Composable
fun SwipeableCard(
    enabled: Boolean,
    onTrash: () -> Unit,
    onArchive: () -> Unit,
    content: @Composable () -> Unit
) {
    val currentOnTrash by rememberUpdatedState(onTrash)
    val currentOnArchive by rememberUpdatedState(onArchive)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> currentOnTrash()
                SwipeToDismissBoxValue.EndToStart -> currentOnArchive()
                SwipeToDismissBoxValue.Settled -> Unit
            }
            // Never stays swiped: the item leaves the list with the feed's own fade. A swiped
            // state kept here would come back with the item after an undo, as an empty card
            false
        }
    )
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = enabled,
        enableDismissFromEndToStart = enabled,
        backgroundContent = {
            val direction = state.dismissDirection
            if (direction == SwipeToDismissBoxValue.Settled) return@SwipeToDismissBox
            val trash = direction == SwipeToDismissBoxValue.StartToEnd
            val container = if (trash) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
            val onContainer = if (trash) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
            Box(
                contentAlignment = if (trash) Alignment.CenterStart else Alignment.CenterEnd,
                modifier = Modifier
                    .fillMaxSize()
                    // The same inset and corners as the card, so the color shows only behind it
                    .padding(6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(container)
                    .padding(horizontal = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (trash) Icons.Default.Delete else Icons.Default.Archive, contentDescription = null, tint = onContainer)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (trash) "Cestino" else "Archivia",
                        color = onContainer,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        content = { Box(modifier = Modifier.background(Color.Transparent)) { content() } }
    )
}
