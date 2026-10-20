package com.project.paperclip.ui.components

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.ui.video.VideoUrlUtil
import com.project.paperclip.util.PdfPageDecoder
import com.project.paperclip.data.model.PdfHighlight
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.ui.unit.sp
import com.project.paperclip.util.AudioPlayerManager
import java.io.File
import java.util.Locale
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import com.project.paperclip.util.RichText
import androidx.compose.material.icons.filled.LinkOff
import com.project.paperclip.security.PrivateItems
import androidx.fragment.app.FragmentActivity
import androidx.compose.material.icons.filled.Lock

/** A private item while private items are locked: nothing of it shows; a tap asks to unlock. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PrivateCard(onClick: () -> Unit, onLongClick: (() -> Unit)?, isSelected: Boolean) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(6.dp)
            .clip(CARD_SHAPE)
            .then(
                if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CARD_SHAPE)
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = CARD_SHAPE,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text("Elemento privato", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Tocca per sbloccare",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Minimum column width of the card boards: a single column on phones, 2-4 on tablets. */
val FEED_COLUMN_MIN_WIDTH = 300.dp

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun FeedCard(
    itemWithDetails: ArchiveItemWithDetails,
    audioPlayerManager: AudioPlayerManager,
    onCardClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleArchive: () -> Unit,
    onDeleteItem: () -> Unit,
    /** Opens the item straight in the editor. Null hides the menu entry. */
    onEditItem: (() -> Unit)? = null,
    /** Toggles a link or PDF between read and "Da leggere". Null hides the menu entry. */
    onToggleRead: (() -> Unit)? = null,
    /** A link was opened from the card: it no longer counts as to be read. */
    onOpened: () -> Unit = {},
    /** The link no longer works (LinkChecker): a badge says so. */
    linkBroken: Boolean = false,
    onChecklistToggle: (String, Boolean) -> Unit,
    onOpenVideo: ((String, String) -> Unit)? = null,
    /** Long press: starts the multi-selection. Null where selection isn't available. */
    onLongClick: (() -> Unit)? = null,
    /** While selecting, every tap on the card toggles its selection instead of opening things. */
    selectionMode: Boolean = false,
    isSelected: Boolean = false
) {
    val context = LocalContext.current
    val item = itemWithDetails.item
    var menuExpanded by remember { mutableStateOf(false) }

    val privateUnlocked by PrivateItems.unlocked.collectAsState()
    if (item.isPrivate && !privateUnlocked) {
        PrivateCard(
            onClick = { if (selectionMode) onCardClick() else (context as? FragmentActivity)?.let { PrivateItems.unlock(it) } },
            onLongClick = onLongClick,
            isSelected = isSelected
        )
        return
    }

    // Clipped before the click handler, so the press ripple follows the rounded shape
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(3.dp)
            .clip(CARD_SHAPE)
            .then(
                if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CARD_SHAPE)
                else Modifier
            )
            .combinedClickable(onClick = onCardClick, onLongClick = onLongClick),
        shape = CARD_SHAPE,
        colors = CardDefaults.cardColors(
            containerColor = if (item.isPinned) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top Media Cover Image (Photo, Video, or Link Preview)
            when (item.itemType) {
                ItemType.PHOTO -> {
                    if (!item.contentUrl.isNullOrBlank()) {
                        AsyncImage(
                            // Remembered so recomposition (e.g. returning to the feed) doesn't rebuild requests
                            model = remember(item.contentUrl) {
                                ImageRequest.Builder(context)
                                    .data(File(item.contentUrl))
                                    .crossfade(true)
                                    .build()
                            },
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp),
                            contentScale = ContentScale.Crop
                        )
                    }
                }

                ItemType.VIDEO -> {
                    if (!item.contentUrl.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .background(Color.Black)
                                .combinedClickable(onLongClick = onLongClick) {
                                    if (onOpenVideo != null && !selectionMode) {
                                        onOpenVideo(item.contentUrl, item.title)
                                    } else {
                                        onCardClick()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (VideoUrlUtil.isDirectVideoFile(item.contentUrl)) {
                                AsyncImage(
                                    model = remember(item.contentUrl) {
                                        ImageRequest.Builder(context)
                                            .data(File(item.contentUrl))
                                            .decoderFactory(VideoFrameDecoder.Factory())
                                            .crossfade(true)
                                            .build()
                                    },
                                    contentDescription = "Copertina Video",
                                    modifier = Modifier.matchParentSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.6f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = "Play Video",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }
                }

                ItemType.LINK -> {
                    if (!item.previewImageUrl.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .combinedClickable(onLongClick = onLongClick) {
                                    if (onOpenVideo != null && !selectionMode && !item.contentUrl.isNullOrBlank()) {
                                        onOpenVideo(item.contentUrl, item.title)
                                        onOpened()
                                    } else {
                                        onCardClick()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = remember(item.previewImageUrl) {
                                    ImageRequest.Builder(context)
                                        .data(item.previewImageUrl)
                                        .crossfade(true)
                                        .build()
                                },
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            if (VideoUrlUtil.isVideoLink(item.contentUrl)) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.6f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = "Guarda Video",
                                        tint = Color.White,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                ItemType.DRAWING -> {
                    if (!item.contentUrl.isNullOrBlank()) {
                        // Drawings are square and shown whole: the board fits cards of any height
                        AsyncImage(
                            model = remember(item.contentUrl) {
                                ImageRequest.Builder(context)
                                    .data(File(item.contentUrl))
                                    .crossfade(true)
                                    .build()
                            },
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .background(Color.White),
                            contentScale = ContentScale.Fit
                        )
                    }
                }

                ItemType.PDF -> {
                    if (!item.contentUrl.isNullOrBlank()) {
                        // Top of the first page, with a badge telling it apart from a photo
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .background(Color.White)
                        ) {
                            AsyncImage(
                                model = remember(item.contentUrl) {
                                    ImageRequest.Builder(context)
                                        .data(File(item.contentUrl))
                                        .decoderFactory(PdfPageDecoder.Factory())
                                        .crossfade(true)
                                        .build()
                                },
                                contentDescription = "Prima pagina del PDF",
                                modifier = Modifier.matchParentSize(),
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter
                            )
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    // App color (Material You on Android 12+), solid to stay readable over the cover
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.PictureAsPdf,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                val highlightCount = remember(item.highlightsJson) {
                                    PdfHighlight.fromJson(item.highlightsJson).size
                                }
                                Text(
                                    text = when (highlightCount) {
                                        0 -> "PDF"
                                        1 -> "PDF · 1 evidenziazione"
                                        else -> "PDF · $highlightCount evidenziazioni"
                                    },
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                else -> { /* No top cover image */ }
            }

            // Card Body Content
            Column(modifier = Modifier.padding(12.dp)) {
                // Header Row: Folder Badge / Pin / Options
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                    // Title, on the same line as the pin and the menu
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (itemWithDetails.folder != null || item.isUnread || linkBroken) Row(
                        modifier = Modifier.padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (itemWithDetails.folder != null) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = itemWithDetails.folder.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        if (item.isUnread) {
                            if (itemWithDetails.folder != null) Spacer(modifier = Modifier.width(10.dp))
                            Icon(
                                imageVector = Icons.Default.Bookmark,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = "Da leggere",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 1
                            )
                        }
                        if (linkBroken) {
                            if (itemWithDetails.folder != null || item.isUnread) Spacer(modifier = Modifier.width(10.dp))
                            Icon(
                                imageVector = Icons.Default.LinkOff,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = "Non raggiungibile",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1
                            )
                        }
                    }
                    }

                    if (selectionMode) {
                        Icon(
                            imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Outlined.Circle,
                            contentDescription = if (isSelected) "Selezionato" else "Non selezionato",
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(4.dp)
                                .size(24.dp)
                        )
                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onTogglePin,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (item.isPinned) Icons.Default.PushPin else Icons.Outlined.PushPin,
                                contentDescription = "Pin",
                                tint = if (item.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Opzioni"
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                if (onEditItem != null) {
                                    DropdownMenuItem(
                                        text = { Text("Modifica") },
                                        onClick = {
                                            menuExpanded = false
                                            onEditItem()
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Default.Edit, contentDescription = null)
                                        }
                                    )
                                }
                                if (onToggleRead != null && item.hasReadState) {
                                    DropdownMenuItem(
                                        text = { Text(if (item.isUnread) "Segna come letto" else "Segna da leggere") },
                                        onClick = {
                                            menuExpanded = false
                                            onToggleRead()
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (item.isUnread) Icons.Outlined.BookmarkBorder else Icons.Default.Bookmark,
                                                contentDescription = null
                                            )
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(if (item.isArchived) "Ripristina nel Feed" else "Archivia") },
                                    onClick = {
                                        menuExpanded = false
                                        onToggleArchive()
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (item.isArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                                            contentDescription = null
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Elimina", color = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        menuExpanded = false
                                        onDeleteItem()
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                if (!item.description.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = remember(item.description) { RichText.render(item.description) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Link URL Row
                if (item.itemType == ItemType.LINK && !item.contentUrl.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(onLongClick = onLongClick) {
                                if (selectionMode) {
                                    onCardClick()
                                } else if (onOpenVideo != null) {
                                    onOpenVideo(item.contentUrl, item.title)
                                    onOpened()
                                } else {
                                    try {
                                        val browserIntent = Intent(Intent.ACTION_VIEW, item.contentUrl.toUri())
                                        context.startActivity(browserIntent)
                                        onOpened()
                                    } catch (_: Exception) {}
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = item.contentUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            if (VideoUrlUtil.isVideoLink(item.contentUrl)) Icons.Default.PlayArrow else Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Apri link",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Audio controls
                if (item.itemType == ItemType.AUDIO) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val currentPlayingPath by audioPlayerManager.currentPath.collectAsState()
                    val isPlaying by audioPlayerManager.isPlaying.collectAsState()
                    val currentPos by audioPlayerManager.currentPositionMs.collectAsState()
                    val totalDuration by audioPlayerManager.totalDurationMs.collectAsState()

                    val isThisAudioPlaying = isPlaying && currentPlayingPath == item.contentUrl
                    val durationMs = item.audioDurationMs ?: totalDuration

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                item.contentUrl?.let { audioPlayerManager.playAudio(it) }
                            },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        ) {
                            Icon(
                                imageVector = if (isThisAudioPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause Audio",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            val progress = if (isThisAudioPlaying && durationMs > 0) {
                                currentPos.toFloat() / durationMs.toFloat()
                            } else 0f

                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = formatAudioDuration(if (isThisAudioPlaying) currentPos else durationMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Checklist items
                if (item.itemType == ItemType.CHECKLIST) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val checklistItems = remember(item.checklistJson) { Converters().toChecklistItems(item.checklistJson) }

                    Column {
                        checklistItems.forEach { checkItem ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(onLongClick = onLongClick) {
                                        if (selectionMode) onCardClick() else onChecklistToggle(checkItem.id, !checkItem.isChecked)
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checkItem.isChecked,
                                    onCheckedChange = { isChecked ->
                                        if (selectionMode) onCardClick() else onChecklistToggle(checkItem.id, isChecked)
                                    }
                                )
                                Text(
                                    text = checkItem.text,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        textDecoration = if (checkItem.isChecked) TextDecoration.LineThrough else TextDecoration.None
                                    ),
                                    color = if (checkItem.isChecked) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Tags Row
                if (itemWithDetails.tags.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemWithDetails.tags.forEach { tag ->
                            Text(
                                text = "#${tag.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

private val CARD_SHAPE = RoundedCornerShape(16.dp)

private fun formatAudioDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
}
