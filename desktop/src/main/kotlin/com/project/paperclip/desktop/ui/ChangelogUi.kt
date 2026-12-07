package com.project.paperclip.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.desktop.update.Updates
import com.project.paperclip.util.RichText

/** One version of CHANGELOG.md: its number and its entries (Markdown, without the "- "). */
data class ChangelogVersion(val version: String, val entries: List<String>)

/** The phone's `Changelog` (Settings → "Novità"): same file, same format. */
object Changelog {
    /** CHANGELOG.md, a resource copied from the project root at build time (`changelogResource`). */
    fun load(): List<ChangelogVersion> =
        runCatching { Changelog::class.java.getResourceAsStream("/CHANGELOG.md")!!.bufferedReader().use { parse(it.readText()) } }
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

/** "Novità" in the settings: the latest versions (all on request) and the guide to the app. */
@Composable
fun ChangelogSection() {
    val versions = remember { Changelog.load() }
    var showAll by remember { mutableStateOf(false) }

    SettingsCard("Novità", "Cosa è cambiato in ogni versione di Paperclip, per telefono e PC.") {
        OutlinedButton(onClick = { Guide.open() }) { Text("Guida all'app") }
        if (versions.isEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Elenco delle novità non disponibile.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SettingsCard
        }
        (if (showAll) versions else versions.take(SHOWN)).forEach { version ->
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Versione ${version.version}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                if (version.version == Updates.installedVersion) {
                    Spacer(Modifier.width(8.dp))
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
                Spacer(Modifier.height(6.dp))
                Row {
                    Box(Modifier.padding(top = 7.dp).size(5.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text(RichText.render(entry), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (versions.size > SHOWN) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { showAll = !showAll }) {
                Text(if (showAll) "Mostra solo le ultime" else "Mostra tutte le versioni")
            }
        }
    }
}

private const val SHOWN = 3
