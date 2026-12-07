package com.project.paperclip.ui.settings

import android.content.Context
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.update.UpdateChecker
import com.project.paperclip.util.RichText

/** One version of CHANGELOG.md: its number and its entries (Markdown, without the "- "). */
internal data class ChangelogVersion(val version: String, val entries: List<String>)

internal object Changelog {
    /** CHANGELOG.md, copied into the assets at build time (`copyChangelog` in app/build.gradle.kts). */
    fun load(context: Context): List<ChangelogVersion> =
        runCatching { context.assets.open("CHANGELOG.md").bufferedReader().use { parse(it.readText()) } }
            .getOrDefault(emptyList())

    /** "## 1.3.0" starts a version, "- " an entry; other lines continue the entry above. */
    fun parse(text: String): List<ChangelogVersion> {
        val versions = mutableListOf<ChangelogVersion>()
        var version: String? = null
        val entries = mutableListOf<String>()
        fun flush() {
            version?.let { versions += ChangelogVersion(it, entries.toList()) }
            entries.clear()
        }
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("## ") -> {
                    flush()
                    version = line.removePrefix("## ").trim()
                }
                version == null || line.isEmpty() || line.startsWith("# ") -> Unit
                line.startsWith("- ") -> entries += line.removePrefix("- ")
                entries.isNotEmpty() -> entries[entries.lastIndex] = entries.last() + " " + line
                else -> entries += line
            }
        }
        flush()
        return versions
    }
}

/** Settings → "Novità": what changed in every version, the installed one marked. */
@Composable
fun ChangelogSection() {
    val context = LocalContext.current
    val versions = remember { Changelog.load(context) }
    val installed = remember { UpdateChecker.installedVersion(context) }

    if (versions.isEmpty()) {
        Text("Elenco delle novità non disponibile.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    versions.forEach { version ->
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Versione ${version.version}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.weight(1f)
                    )
                    if (version.version == installed) {
                        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                "Installata",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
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
                        Text(
                            RichText.render(entry),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}
