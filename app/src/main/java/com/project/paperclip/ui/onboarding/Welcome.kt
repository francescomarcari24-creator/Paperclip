package com.project.paperclip.ui.onboarding

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.ui.settings.ChangelogVersion
import com.project.paperclip.update.UpdateChecker
import com.project.paperclip.util.RichText

/** What the app shows first, past the lock screen: the guide after a new install, the news after an update. */
sealed interface Welcome {
    data object Nothing : Welcome
    data object Guide : Welcome
    data class News(val versions: List<ChangelogVersion>) : Welcome

    companion object {
        /**
         * [lastSeen]: the version that last opened (null: none since this was recorded, 1.4.0);
         * [freshInstall]: installed and never updated. [versions]: the changelog, newest first.
         * Same rules as the PC's `Welcome.decide`.
         */
        fun decide(current: String, lastSeen: String?, freshInstall: Boolean, versions: List<ChangelogVersion>): Welcome = when {
            lastSeen == null && freshInstall -> Guide
            lastSeen == null -> news(versions.filter { it.version == current })
            UpdateChecker.isNewer(current, lastSeen) ->
                news(versions.filter { UpdateChecker.isNewer(it.version, lastSeen) && !UpdateChecker.isNewer(it.version, current) })
            else -> Nothing
        }

        private fun news(versions: List<ChangelogVersion>): Welcome = if (versions.isEmpty()) Nothing else News(versions)

        /** Installed and never updated since (an update changes lastUpdateTime). */
        fun isFreshInstall(context: Context): Boolean = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.firstInstallTime == info.lastUpdateTime
        }.getOrDefault(false)
    }
}

/** "Novità della versione …": what changed in the versions brought by the last update. */
@Composable
fun NewsDialog(versions: List<ChangelogVersion>, onDone: () -> Unit, onOpenGuide: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Default.NewReleases, contentDescription = null) },
        title = { Text("Novità della versione ${versions.first().version}") },
        text = {
            Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("Paperclip è stato aggiornato. Ecco cosa cambia:", color = MaterialTheme.colorScheme.onSurfaceVariant)
                versions.forEach { version ->
                    if (versions.size > 1) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Versione ${version.version}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    }
                    version.entries.forEach { entry ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Row {
                            Box(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .size(5.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(RichText.render(entry), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDone) { Text("Ho capito") } },
        dismissButton = { TextButton(onClick = { onDone(); onOpenGuide() }) { Text("Guida all'app") } }
    )
}
