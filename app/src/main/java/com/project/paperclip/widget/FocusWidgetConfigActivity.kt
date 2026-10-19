package com.project.paperclip.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.lifecycleScope
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.security.SecurityManager
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.security.WidgetUnlock
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.ui.components.FOLDER_INDENT
import com.project.paperclip.ui.lock.PinEntry
import com.project.paperclip.ui.theme.PaperclipTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Chooses what a "Paperclip · Elenco" widget shows: a checklist or a folder. Opened by the
 * launcher when the widget is placed, and from the widget's own button. With the PIN lock on,
 * the list of titles shows only after the PIN or the fingerprint.
 */
class FocusWidgetConfigActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Leaving without a choice cancels the placement
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val uiPreferences = UiPreferences(applicationContext)
        val securityPreferences = SecurityPreferences(applicationContext)
        val securityManager = SecurityManager(applicationContext)

        setContent {
            val themeMode = uiPreferences.themeModeFlow.collectAsState(initial = null).value ?: return@setContent
            val accentColor = uiPreferences.accentColorFlow.collectAsState(initial = null).value ?: return@setContent
            val lockEnabled = securityPreferences.isLockEnabledFlow.collectAsState(initial = null).value ?: return@setContent
            var unlocked by remember { mutableStateOf(!lockEnabled || WidgetUnlock.isUnlocked(this)) }
            val scope = rememberCoroutineScope()
            PaperclipTheme(themeMode = themeMode, accentColor = accentColor) {
                Scaffold(
                    topBar = {
                        AppTopBar(
                            title = { Text("Cosa mostrare nel widget") },
                            navigationIcon = {
                                IconButton(onClick = ::finish) { Icon(Icons.Default.Close, contentDescription = "Annulla") }
                            }
                        )
                    }
                ) { padding ->
                    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                        if (unlocked) {
                            TargetList(onChoose = { target -> choose(widgetId, target) })
                        } else {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                PinEntry(securityManager, securityPreferences) {
                                    // Unlocked here: the widget shows its content too, for the usual time
                                    scope.launch { WidgetUnlock.unlock(applicationContext) }
                                    unlocked = true
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun choose(widgetId: Int, target: FocusTarget) {
        FocusWidgetTargets.set(applicationContext, widgetId, target)
        lifecycleScope.launch {
            FocusWidget().updateAll(applicationContext)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
            finish()
        }
    }
}

private class TargetChoices(
    val checklists: List<Pair<Long, String>>,
    val folders: List<Triple<Long, String, Int>>
)

@Composable
private fun TargetList(onChoose: (FocusTarget) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var choices by remember { mutableStateOf<TargetChoices?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val database = PaperclipDatabase.getDatabase(context)
        val checklists = ArchiveRepository(database).getFilteredItemsFlow(type = ItemType.CHECKLIST).first()
            .map { it.item }
            .filterNot { it.isPrivate }
            .map { it.id to it.title.ifBlank { "Checklist" } }
        val folders = FolderTree(database.folderDao().getAllFolders()).entries.map { (folder, depth) -> Triple(folder.id, folder.name, depth) }
        choices = TargetChoices(checklists, folders)
    }
    val loaded = choices ?: return
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item { SectionTitle("Checklist", "Le voci si spuntano direttamente dal widget") }
        if (loaded.checklists.isEmpty()) item { EmptyHint("Nessuna checklist nell'archivio") }
        items(loaded.checklists, key = { "c${it.first}" }) { (id, title) ->
            ChoiceRow(Icons.Default.Checklist, title, depth = 0) { onChoose(FocusTarget.Checklist(id)) }
        }
        item { SectionTitle("Cartelle", "Gli elementi della cartella e delle sue sottocartelle") }
        if (loaded.folders.isEmpty()) item { EmptyHint("Nessuna cartella") }
        items(loaded.folders, key = { "f${it.first}" }) { (id, name, depth) ->
            ChoiceRow(Icons.Default.Folder, name, depth) { onChoose(FocusTarget.FolderItems(id)) }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.primary)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ChoiceRow(icon: ImageVector, title: String, depth: Int, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = FOLDER_INDENT * depth)
    ) {
        Row(
            modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
