package com.project.paperclip.wear.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.project.paperclip.wear.PhoneClient

/**
 * A photo item, fetched from the phone already scaled down for the watch. It's kept while the
 * screen is open, so reloads after a change don't download it again.
 */
@Composable
fun PhotoView(itemId: Long, phoneClient: PhoneClient) {
    var bitmap by remember(itemId) { mutableStateOf<Bitmap?>(null) }
    var loaded by remember(itemId) { mutableStateOf(false) }
    LaunchedEffect(itemId) {
        bitmap = phoneClient.fetchImage(itemId)
        loaded = true
    }

    val image = bitmap
    when {
        image != null -> Image(
            bitmap = image.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .aspectRatio(image.width.toFloat() / image.height)
                .clip(RoundedCornerShape(16.dp))
        )
        !loaded -> Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        else -> Text(
            "Immagine non disponibile",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
        )
    }
}
