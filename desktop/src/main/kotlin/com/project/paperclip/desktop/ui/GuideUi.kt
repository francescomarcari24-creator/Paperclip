package com.project.paperclip.desktop.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.project.paperclip.desktop.DesktopSettings
import com.project.paperclip.desktop.update.Updates
import com.project.paperclip.util.RichText

private class GuidePage(val icon: ImageVector, val title: String, val text: String, val points: List<String>)

private val PAGES = listOf(
    GuidePage(
        Icons.Outlined.AttachFile, "Benvenuto in Paperclip",
        "Il tuo archivio personale, ora anche sul PC: lo stesso del telefono, con gli stessi elementi.",
        listOf(
            "Link, foto, video, audio, note, liste, disegni e PDF",
            "Nessun account e nessun server: l'archivio resta sui tuoi dispositivi",
            "Usa \"Avanti\" per scoprire come si usa"
        )
    ),
    GuidePage(
        Icons.Outlined.AddCircle, "Salva in un attimo",
        "Crea un elemento dalla barra laterale, oppure porta dentro quello che hai già.",
        listOf(
            "Trascina file e immagini nella finestra per archiviarli",
            "Registratore, disegno e PDF da immagini integrati",
            "Foto e video arrivano dall'app Fotocamera di Windows",
            "Importa da Google Keep, Pocket e dai segnalibri del browser"
        )
    ),
    GuidePage(
        Icons.Outlined.FolderOpen, "Organizza e ritrova",
        "Cartelle, anche una dentro l'altra, e tag per ordinare tutto.",
        listOf(
            "Fissa in cima ciò che usi spesso; i link non aperti restano \"Da leggere\"",
            "La ricerca guarda anche dentro articoli, PDF e testo nelle foto",
            "Regole automatiche spostano o etichettano i nuovi elementi",
            "Riscopri riporta ogni giorno in cima qualcosa di vecchio"
        )
    ),
    GuidePage(
        Icons.Outlined.Keyboard, "Scorciatoie",
        "Le azioni più frequenti si fanno dalla tastiera.",
        listOf(
            "Ctrl+N nuova nota, Ctrl+L nuovo link",
            "Ctrl+F cerca, Ctrl+E modifica l'elemento aperto",
            "Ctrl+, apre le impostazioni",
            "Chiudendo la finestra Paperclip resta nell'area di notifica (si cambia nelle impostazioni)"
        )
    ),
    GuidePage(
        Icons.Outlined.MenuBook, "Leggi con calma",
        "Dei link salvati Paperclip tiene una copia offline da leggere senza distrazioni.",
        listOf(
            "Evidenzia e annota il testo di articoli e PDF",
            "Fatti leggere un articolo ad alta voce",
            "Le evidenziazioni fatte sul telefono si ritrovano qui, e viceversa"
        )
    ),
    GuidePage(
        Icons.Outlined.Alarm, "Promemoria",
        "Imposta un promemoria mentre crei un elemento o dal suo dettaglio.",
        listOf(
            "Una volta sola o nei giorni della settimana che scegli",
            "Una notifica di Windows mostra titolo e descrizione",
            "Arrivano finché Paperclip è aperto, anche nascosto nell'area di notifica"
        )
    ),
    GuidePage(
        Icons.Outlined.Lock, "Privato e al sicuro",
        "Gli elementi privati restano nascosti finché non sblocchi con Windows Hello.",
        listOf(
            "Backup manuali o automatici, anche cifrati con una password",
            "Gli stessi file di backup del telefono: puoi ripristinarli in entrambi i versi"
        )
    ),
    GuidePage(
        Icons.Outlined.Sync, "Sui tuoi dispositivi",
        "Associa il telefono una volta da \"Dispositivi\" e l'archivio resta uguale su entrambi.",
        listOf(
            "Sincronizzazione diretta, senza server, in Wi-Fi",
            "Senza una rete comune passa dal Bluetooth",
            "Puoi rivedere questa guida da Impostazioni → Novità"
        )
    ),
)

/** What the window shows first: the guide after a new install, the news after an update. */
sealed interface Welcome {
    data object Nothing : Welcome
    data object Guide : Welcome
    data class News(val versions: List<ChangelogVersion>) : Welcome

    companion object {
        /**
         * [lastSeen]: the version that last started here (null: none since this was recorded, 1.4.0);
         * [archiveExisted]: whether an archive was already on disk, i.e. an older version ran.
         * [versions]: the changelog, newest first.
         */
        fun decide(current: String, lastSeen: String?, archiveExisted: Boolean, versions: List<ChangelogVersion>): Welcome = when {
            lastSeen == null && !archiveExisted -> Guide
            lastSeen == null -> News(versions.filter { it.version == current }).orNothing()
            Updates.isNewer(current, lastSeen) ->
                News(versions.filter { Updates.isNewer(it.version, lastSeen) && !Updates.isNewer(it.version, current) }).orNothing()
            else -> Nothing
        }

        private fun News.orNothing(): Welcome = if (versions.isEmpty()) Nothing else this
    }
}

/** The guide (first start, then from Settings → Novità) and the news after an update. */
object Guide {
    var visible by mutableStateOf(false)
    var news by mutableStateOf<List<ChangelogVersion>>(emptyList())
    private const val KEY_LAST_VERSION = "lastSeenVersion"

    fun open() {
        visible = true
    }

    /** First thing in main(), before anything creates the archive: [archiveExisted] tells an update. */
    fun onAppStart(archiveExisted: Boolean) {
        val current = Updates.installedVersion
        val lastSeen = DesktopSettings.get(KEY_LAST_VERSION)
        if (lastSeen != current) DesktopSettings.set(KEY_LAST_VERSION, current)
        when (val welcome = Welcome.decide(current, lastSeen, archiveExisted, Changelog.load())) {
            Welcome.Guide -> visible = true
            is Welcome.News -> news = welcome.versions
            Welcome.Nothing -> Unit
        }
    }
}

/** Put in the window: the guide while [Guide.visible], else the news of an update. */
@Composable
fun GuideHost() {
    if (Guide.visible) GuideDialog(onDone = { Guide.visible = false })
    else if (Guide.news.isNotEmpty()) NewsDialog(Guide.news, onDone = { Guide.news = emptyList() })
}

/** "Novità": what changed in the versions installed with the last update. */
@Composable
private fun NewsDialog(versions: List<ChangelogVersion>, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Outlined.NewReleases, contentDescription = null) },
        title = { Text("Novità della versione ${versions.first().version}") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("Paperclip è stato aggiornato. Ecco cosa cambia:", color = MaterialTheme.colorScheme.onSurfaceVariant)
                versions.forEach { version ->
                    if (versions.size > 1) {
                        Spacer(Modifier.height(12.dp))
                        Text("Versione ${version.version}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    }
                    version.entries.forEach { entry ->
                        Spacer(Modifier.height(8.dp))
                        Row {
                            Box(Modifier.padding(top = 7.dp).size(5.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Text(RichText.render(entry), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDone) { Text("Ho capito") } },
        dismissButton = { TextButton(onClick = { onDone(); Guide.open() }) { Text("Guida all'app") } }
    )
}

@Composable
private fun GuideDialog(onDone: () -> Unit) {
    var page by remember { mutableStateOf(0) }
    val last = page == PAGES.lastIndex
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.width(620.dp).height(560.dp)
        ) {
            Column(Modifier.fillMaxSize().padding(24.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDone, enabled = !last, modifier = Modifier.alpha(if (last) 0f else 1f)) { Text("Salta") }
                }
                Crossfade(page, modifier = Modifier.weight(1f), label = "guide") { index -> PageContent(PAGES[index]) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PAGES.indices.forEach { PageDot(it == page) }
                    }
                    if (page > 0) TextButton(onClick = { page-- }) { Text("Indietro") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { if (last) onDone() else page++ }) { Text(if (last) "Inizia" else "Avanti") }
                }
            }
        }
    }
}

@Composable
private fun PageContent(page: GuidePage) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(88.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(page.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(page.title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            page.text,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        page.points.forEach { point ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Box(Modifier.padding(top = 8.dp).size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                Spacer(Modifier.width(12.dp))
                Text(point, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PageDot(selected: Boolean) {
    val width by animateDpAsState(if (selected) 20.dp else 8.dp, label = "dot")
    val color by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        label = "dotColor"
    )
    Box(Modifier.height(8.dp).width(width).background(color, CircleShape))
}
