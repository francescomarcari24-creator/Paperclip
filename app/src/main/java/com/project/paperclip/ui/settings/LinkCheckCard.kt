package com.project.paperclip.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.linkcheck.LinkChecker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The weekly check for links that no longer work: how many, when, and "Controlla ora". */
@Composable
fun LinkCheckCard() {
    val context = LocalContext.current.applicationContext
    val broken by remember { LinkChecker.brokenFlow(context) }.collectAsState(initial = emptyMap())
    val lastRun by remember { LinkChecker.lastRunFlow(context) }.collectAsState(initial = null)
    val running by remember { LinkChecker.isRunningFlow(context) }.collectAsState(initial = false)

    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.LinkOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Link non raggiungibili", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append("Una volta a settimana i link salvati vengono controllati. ")
                        append(
                            when (broken.size) {
                                0 -> "Nessun link rotto"
                                1 -> "1 link non funziona più"
                                else -> "${broken.size} link non funzionano più"
                            }
                        )
                        lastRun?.let { append(" (ultimo controllo: ${DATE_FORMAT.format(Date(it))})") }
                        append(".")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (running) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp).padding(start = 4.dp))
            } else {
                TextButton(onClick = { LinkChecker.runNow(context) }) { Text("Controlla ora") }
            }
        }
    }
}

private val DATE_FORMAT = SimpleDateFormat("d MMM HH:mm", Locale.ITALIAN)
