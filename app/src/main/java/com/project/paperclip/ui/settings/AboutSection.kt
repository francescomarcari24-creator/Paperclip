package com.project.paperclip.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.update.UpdateChecker

/** An open source component the app ships with, its license and its home page. */
private data class Component(val name: String, val use: String, val license: String, val url: String)

private val COMPONENTS = listOf(
    Component("Kotlin e kotlinx.coroutines", "Linguaggio e codice asincrono", "Apache 2.0", "https://kotlinlang.org"),
    Component("Jetpack Compose e Material 3", "Interfaccia e icone", "Apache 2.0", "https://developer.android.com/jetpack/compose"),
    Component("AndroidX (Room, WorkManager, DataStore, Navigation, Biometric, Glance)", "Database, lavori in background, impostazioni, blocco, widget", "Apache 2.0", "https://developer.android.com/jetpack/androidx"),
    Component("CameraX", "Fotocamera e videocamera nell'app", "Apache 2.0", "https://developer.android.com/media/camera/camerax"),
    Component("Material Components e material-color-utilities", "Temi e colore dell'app", "Apache 2.0", "https://github.com/material-foundation/material-color-utilities"),
    Component("Coil", "Caricamento di immagini e anteprime video", "Apache 2.0", "https://coil-kt.github.io/coil/"),
    Component("jsoup", "Lettura delle pagine web e dei feed RSS", "MIT", "https://jsoup.org"),
    Component("Gson", "Backup e sincronizzazione (JSON)", "Apache 2.0", "https://github.com/google/gson"),
    Component("JmDNS", "Scoperta dei dispositivi in rete locale", "Apache 2.0", "https://github.com/jmdns/jmdns"),
    Component("PdfBox-Android (Apache PDFBox)", "Testo dei PDF", "Apache 2.0", "https://github.com/TomRoush/PdfBox-Android"),
    Component("Readability.js (Mozilla)", "Copia offline degli articoli", "Apache 2.0", "https://github.com/mozilla/readability"),
    Component("StevenBlack/hosts", "Elenco dei domini pubblicitari bloccati nel browser", "MIT", "https://github.com/StevenBlack/hosts"),
)

private val GOOGLE_SERVICES = listOf(
    Component("ML Kit (riconoscimento del testo, scanner di documenti)", "OCR di foto e PDF, scansione", "Termini di Google", "https://developers.google.com/ml-kit/terms"),
    Component("Google Play services (Nearby, Wearable)", "Sincronizzazione senza Wi-Fi, smartwatch", "Termini di Google", "https://developers.google.com/terms"),
)

/** "Informazioni": privacy, license, the software the app is made of, credits. */
@Composable
fun AboutSection() {
    val context = LocalContext.current
    val version = remember { UpdateChecker.installedVersion(context) }
    val open: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    AboutCard(Icons.Default.Shield, "Privacy") {
        Paragraph("Paperclip non ha account, pubblicità né statistiche d'uso. L'archivio resta sui tuoi dispositivi e non viene mai inviato allo sviluppatore né a terze parti.")
        Paragraph("La sincronizzazione avviene solo tra i dispositivi che hai associato, direttamente tra loro, senza server. I backup vanno solo dove li salvi tu.")
        Paragraph("L'app si collega a Internet solo per: le pagine dei link che salvi o apri nel browser integrato (copia offline, anteprime, verifica dei link non raggiungibili), i feed RSS a cui ti iscrivi, l'elenco dei domini pubblicitari da GitHub e il controllo degli aggiornamenti su GitHub, che legge solo il numero dell'ultima versione.")
        Paragraph("Riconoscimento del testo e scanner di documenti usano ML Kit di Google: le immagini sono elaborate sul telefono, ma Google può raccogliere dati diagnostici e di utilizzo anonimi di questi servizi secondo i propri termini. Sincronizzazione senza Wi-Fi e smartwatch passano da Google Play services sul dispositivo.", last = true)
    }
    Spacer(modifier = Modifier.height(12.dp))

    AboutCard(Icons.Default.Gavel, "Licenza") {
        Paragraph("Paperclip $version è software libero e open source, distribuito con licenza MIT: puoi usarlo, studiarlo, modificarlo e ridistribuirlo. Il codice sorgente è su GitHub.")
        Row {
            TextButton(onClick = { open(UpdateChecker.PROJECT_URL) }) { Text("Codice sorgente") }
            TextButton(onClick = { open("${UpdateChecker.PROJECT_URL}/blob/main/LICENSE") }) { Text("Licenza MIT") }
        }
    }
    Spacer(modifier = Modifier.height(12.dp))

    AboutCard(Icons.Default.Code, "Software usato") {
        Paragraph("Paperclip è costruito con questi componenti open source, ognuno con la propria licenza. Tocca un nome per aprirne la pagina.")
        COMPONENTS.forEach { ComponentRow(it, open) }
        Spacer(modifier = Modifier.height(8.dp))
        Text("Servizi Google (non open source)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        GOOGLE_SERVICES.forEach { ComponentRow(it, open) }
    }
    Spacer(modifier = Modifier.height(12.dp))

    AboutCard(Icons.Default.Favorite, "Crediti") {
        Paragraph("Sviluppato da francescomarcari24-creator.")
        Paragraph("Grazie agli autori dei progetti open source elencati sopra, in particolare Mozilla per Readability e Steven Black per l'elenco dei domini pubblicitari.", last = true)
    }
}

@Composable
private fun AboutCard(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            }
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Paragraph(text: String, last: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!last) Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun ComponentRow(component: Component, open: (String) -> Unit) {
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { open(component.url) }
            .padding(vertical = 4.dp)
    ) {
        Text(component.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
        Text(
            "${component.use} · ${component.license}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
