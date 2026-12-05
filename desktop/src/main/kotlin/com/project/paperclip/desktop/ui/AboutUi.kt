package com.project.paperclip.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.desktop.update.Updates
import kotlinx.coroutines.launch

/** An open source component the app ships with, its license and its home page. */
private data class Component(val name: String, val use: String, val license: String, val url: String)

private val COMPONENTS = listOf(
    Component("Kotlin e kotlinx.coroutines", "Linguaggio e codice asincrono", "Apache 2.0", "https://kotlinlang.org"),
    Component("Compose Multiplatform e Material 3", "Interfaccia e icone", "Apache 2.0", "https://www.jetbrains.com/compose-multiplatform/"),
    Component("AndroidX Room e SQLite", "Database dell'archivio, lo stesso del telefono", "Apache 2.0", "https://developer.android.com/jetpack/androidx/releases/room"),
    Component("sqlite-jdbc (SQLite)", "Motore del database", "Apache 2.0 (SQLite: pubblico dominio)", "https://github.com/xerial/sqlite-jdbc"),
    Component("jsoup", "Lettura delle pagine web e dei feed RSS", "MIT", "https://jsoup.org"),
    Component("Readability4J", "Copia offline degli articoli", "Apache 2.0", "https://github.com/dankito/Readability4J"),
    Component("Gson e JSON-java", "Backup e sincronizzazione (JSON)", "Apache 2.0 / pubblico dominio", "https://github.com/google/gson"),
    Component("JmDNS", "Scoperta dei dispositivi in rete locale", "Apache 2.0", "https://github.com/jmdns/jmdns"),
    Component("JNA", "Bluetooth e funzioni di Windows", "Apache 2.0 / LGPL 2.1", "https://github.com/java-native-access/jna"),
    Component("Apache PDFBox", "PDF: testo, evidenziazioni, scansioni", "Apache 2.0", "https://pdfbox.apache.org"),
    Component("OpenJDK", "Runtime Java incluso nell'installazione", "GPL 2.0 con Classpath Exception", "https://openjdk.org"),
)

/** "Informazioni": privacy, license, the software the app is made of, credits. */
@Composable
fun AboutSection() {
    val scope = rememberCoroutineScope()
    val open: (String) -> Unit = { url -> scope.launch { MediaFiles.browse(url) } }
    var showComponents by remember { mutableStateOf(false) }

    SettingsCard("Informazioni", "Paperclip ${Updates.installedVersion} per Windows") {
        Heading("Privacy")
        Paragraph("Paperclip non ha account, pubblicità né statistiche d'uso. L'archivio resta sul tuo PC (in %LOCALAPPDATA%\\Paperclip) e non viene mai inviato allo sviluppatore né a terze parti.")
        Paragraph("La sincronizzazione avviene solo con i dispositivi che hai associato, direttamente tra loro (rete locale o Bluetooth), senza server. I backup vanno solo dove li salvi tu.")
        Paragraph("L'app si collega a Internet solo per: le pagine dei link che salvi (copia offline, anteprime, verifica dei link non raggiungibili), i feed RSS a cui ti iscrivi e il controllo degli aggiornamenti su GitHub, che legge solo il numero dell'ultima versione. Windows Hello e la lettura ad alta voce usano le funzioni di Windows sul PC.")

        Heading("Licenza")
        Paragraph("Paperclip è software libero e open source, distribuito con licenza MIT: puoi usarlo, studiarlo, modificarlo e ridistribuirlo.")
        Row {
            TextButton(onClick = { open(Updates.PROJECT_URL) }) { Text("Codice sorgente") }
            TextButton(onClick = { open("${Updates.PROJECT_URL}/blob/main/LICENSE") }) { Text("Licenza MIT") }
        }

        Heading("Software usato")
        Paragraph("Paperclip è costruito con componenti open source, ognuno con la propria licenza.")
        TextButton(onClick = { showComponents = !showComponents }) {
            Text(if (showComponents) "Nascondi l'elenco" else "Mostra l'elenco (${COMPONENTS.size})")
        }
        if (showComponents) COMPONENTS.forEach { ComponentRow(it, open) }

        Heading("Crediti")
        Paragraph("Sviluppato da francescomarcari24-creator. Grazie agli autori dei progetti open source elencati sopra.", last = true)
    }
}

@Composable
private fun Heading(text: String) {
    Spacer(Modifier.height(4.dp))
    Text(text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun Paragraph(text: String, last: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!last) Spacer(Modifier.height(8.dp))
}

@Composable
private fun ComponentRow(component: Component, open: (String) -> Unit) {
    HorizontalDivider(Modifier.padding(vertical = 2.dp))
    Column(Modifier.fillMaxWidth().clickable { open(component.url) }.padding(vertical = 4.dp, horizontal = 4.dp)) {
        Text(component.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
        Text("${component.use} · ${component.license}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
