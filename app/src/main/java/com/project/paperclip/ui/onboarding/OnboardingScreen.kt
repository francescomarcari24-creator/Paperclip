package com.project.paperclip.ui.onboarding

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.project.paperclip.ui.components.readableWidth
import kotlinx.coroutines.launch

private class GuidePage(val icon: ImageVector, val title: String, val text: String, val points: List<String>)

private val PAGES = listOf(
    GuidePage(
        Icons.Default.AttachFile, "Benvenuto in Paperclip",
        "Il tuo archivio personale: tutto ciò che vuoi conservare, in un posto solo.",
        listOf(
            "Link, foto, video, audio, note, liste, disegni e PDF",
            "Nessun account e nessun server: l'archivio resta sui tuoi dispositivi",
            "Scorri per scoprire come si usa"
        )
    ),
    GuidePage(
        Icons.Default.AddCircle, "Salva in un attimo",
        "Il pulsante + nel feed sceglie cosa creare. Puoi salvare anche da fuori dell'app.",
        listOf(
            "Condividi un link, una foto o un audio da un'altra app verso Paperclip",
            "Widget, scorciatoie dell'icona e riquadro delle Impostazioni rapide",
            "Fotocamera, registratore e scanner di documenti integrati",
            "Importa da Google Keep, Pocket e dai segnalibri del browser"
        )
    ),
    GuidePage(
        Icons.Default.FolderOpen, "Organizza e ritrova",
        "Cartelle, anche una dentro l'altra, e tag per ordinare tutto.",
        listOf(
            "Fissa in cima ciò che usi spesso; i link non aperti restano \"Da leggere\"",
            "La ricerca guarda anche dentro articoli, PDF e testo nelle foto",
            "Regole automatiche spostano o etichettano i nuovi elementi",
            "Riscopri riporta ogni giorno in cima qualcosa di vecchio"
        )
    ),
    GuidePage(
        Icons.Default.Swipe, "Gesti nel feed",
        "Ogni scheda si può scorrere di lato.",
        listOf(
            "Verso destra: nel cestino, recuperabile per 30 giorni",
            "Verso sinistra: nell'archivio",
            "\"Annulla\" in basso rimette subito le cose a posto",
            "Tieni premuto per selezionarne più di una"
        )
    ),
    GuidePage(
        Icons.Default.MenuBook, "Leggi con calma",
        "Dei link salvati Paperclip tiene una copia offline da leggere senza distrazioni.",
        listOf(
            "Evidenzia e annota il testo di articoli e PDF",
            "Fatti leggere un articolo ad alta voce, anche a schermo spento",
            "Le registrazioni audio vengono trascritte sul telefono"
        )
    ),
    GuidePage(
        Icons.Default.Alarm, "Promemoria",
        "Imposta un promemoria mentre crei un elemento o dal suo dettaglio.",
        listOf(
            "Una volta sola o nei giorni della settimana che scegli",
            "La notifica mostra titolo e descrizione, e da lì puoi posticiparla",
            "Con il blocco dell'archivio attivo la notifica non mostra il contenuto"
        )
    ),
    GuidePage(
        Icons.Default.Lock, "Privato e al sicuro",
        "Proteggi l'archivio dalle Impostazioni → Sicurezza e privacy.",
        listOf(
            "PIN o impronta per aprire l'app",
            "Elementi privati, visibili solo dopo lo sblocco del telefono",
            "Backup manuali o automatici, anche cifrati con una password"
        )
    ),
    GuidePage(
        Icons.Default.Sync, "Sui tuoi dispositivi",
        "Associa i tuoi dispositivi una volta e l'archivio resta uguale ovunque.",
        listOf(
            "Sincronizzazione diretta tra telefoni, tablet e l'app per Windows",
            "In Wi-Fi o, senza rete comune, via Bluetooth",
            "Sullo smartwatch Wear OS: feed, note, liste e registrazioni",
            "Puoi rivedere questa guida da Impostazioni → Guida all'app"
        )
    ),
)

/** The guide to the app: shown once at first start, then from Settings → "Guida all'app". */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pagerState = rememberPagerState { PAGES.size }
    val scope = rememberCoroutineScope()
    val last = pagerState.currentPage == PAGES.lastIndex
    BackHandler {
        if (pagerState.currentPage > 0) scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
        else onDone()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                // Hidden on the last page, where "Inizia" closes the guide; it keeps its height
                TextButton(onClick = onDone, enabled = !last, modifier = Modifier.alpha(if (last) 0f else 1f)) { Text("Salta") }
            }
            HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { index ->
                PageContent(PAGES[index])
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PAGES.indices.forEach { i -> PageDot(selected = i == pagerState.currentPage) }
                }
                Button(onClick = {
                    if (last) onDone() else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                }) { Text(if (last) "Inizia" else "Avanti") }
            }
        }
    }
}

@Composable
private fun PageContent(page: GuidePage) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .readableWidth()
                .padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(112.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(page.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(56.dp))
            }
            Spacer(modifier = Modifier.height(32.dp))
            Text(
                page.title,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                page.text,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(24.dp))
            page.points.forEach { point ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Box(
                        modifier = Modifier.padding(top = 8.dp).size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(point, style = MaterialTheme.typography.bodyMedium)
                }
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
    Box(modifier = Modifier.height(8.dp).width(width).background(color, CircleShape))
}
