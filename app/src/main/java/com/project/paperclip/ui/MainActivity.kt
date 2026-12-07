package com.project.paperclip.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.project.paperclip.backup.BackupPassword
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.ui.settings.RestorePasswordDialog
import com.project.paperclip.ui.share.ImportFileActivity
import com.project.paperclip.sync.AutoSync
import java.io.File
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.reminder.ReminderScheduler
import com.project.paperclip.sharing.DeletedItems
import com.project.paperclip.security.SecurityManager
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.security.WidgetUnlock
import com.project.paperclip.security.PrivateItems
import com.project.paperclip.resurface.ResurfacePreferences
import com.project.paperclip.ui.navigation.PaperclipAppNav
import com.project.paperclip.ui.theme.PaperclipTheme
import com.project.paperclip.ui.viewmodel.AddEditViewModel
import com.project.paperclip.ui.viewmodel.MainViewModel
import com.project.paperclip.util.AdBlockListUpdater
import com.project.paperclip.util.AudioPlayerManager
import com.project.paperclip.util.AudioRecorderManager
import com.project.paperclip.util.BackupManager
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.P2PSyncManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : FragmentActivity() {

    private lateinit var database: PaperclipDatabase
    private lateinit var repository: ArchiveRepository
    private lateinit var fileStorageManager: FileStorageManager
    private lateinit var audioRecorderManager: AudioRecorderManager
    private lateinit var audioPlayerManager: AudioPlayerManager
    private lateinit var securityPreferences: SecurityPreferences
    private lateinit var uiPreferences: UiPreferences
    private lateinit var resurfacePreferences: ResurfacePreferences
    private lateinit var securityManager: SecurityManager
    private lateinit var backupManager: BackupManager
    private lateinit var p2pSyncManager: P2PSyncManager
    private lateinit var reminderScheduler: ReminderScheduler

    /** Item to open, from a tapped reminder notification; null once the detail screen is shown. */
    private val pendingOpenItemId = MutableStateFlow<Long?>(null)

    /** New item requested by the home screen widget: an [ItemType] name or [WIDGET_ADD_ANY]. */
    private val pendingAddType = MutableStateFlow<String?>(null)

    /** A `.paperclip` file opened or shared from another app (SharePackage). */
    private val pendingShareImport = MutableStateFlow<Uri?>(null)

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(repository, fileStorageManager, uiPreferences, resurfacePreferences, reminderScheduler, DeletedItems.get(applicationContext))
    }

    private val addEditViewModel: AddEditViewModel by viewModels {
        AddEditViewModel.Factory(repository, fileStorageManager, audioRecorderManager, audioPlayerManager, reminderScheduler)
    }

    // Export Launcher
    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                Toast.makeText(this@MainActivity, "Esportazione backup in corso...", Toast.LENGTH_SHORT).show()
                val success = backupManager.exportBackup(uri)
                if (success) {
                    Toast.makeText(this@MainActivity, "Backup esportato con successo!", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this@MainActivity, "Errore durante l'esportazione del backup", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** A protected backup waiting for its password; [wrong]: the last one tried didn't open it. */
    private data class PasswordRequest(val uri: Uri, val wrong: Boolean)

    private val pendingBackupPassword = MutableStateFlow<PasswordRequest?>(null)

    // Import Launcher
    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                // A backup of this device opens with the password from the settings, without asking
                val password = if (backupManager.isEncrypted(uri)) BackupPassword.get(this@MainActivity) else null
                restoreBackup(uri, password, asked = false)
            }
        }
    }

    /** [asked]: [password] was typed by the user, so a wrong one is reported in the dialog. */
    private suspend fun restoreBackup(uri: Uri, password: CharArray?, asked: Boolean) {
        val encrypted = backupManager.isEncrypted(uri)
        if (encrypted && password == null) {
            pendingBackupPassword.value = PasswordRequest(uri, wrong = false)
            return
        }
        Toast.makeText(this, "Ripristino backup in corso...", Toast.LENGTH_SHORT).show()
        val result = backupManager.importBackup(uri, password)
        password?.fill(' ')
        when (result) {
            BackupManager.ImportResult.SUCCESS ->
                Toast.makeText(this, "Backup ripristinato con successo!", Toast.LENGTH_LONG).show()
            BackupManager.ImportResult.PASSWORD_NEEDED, BackupManager.ImportResult.WRONG_PASSWORD ->
                pendingBackupPassword.value = PasswordRequest(uri, wrong = asked)
            BackupManager.ImportResult.FAILED ->
                Toast.makeText(this, "Errore o file di backup non valido", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        database = PaperclipDatabase.getDatabase(applicationContext)
        repository = ArchiveRepository(database)
        fileStorageManager = FileStorageManager(applicationContext)
        audioRecorderManager = AudioRecorderManager(applicationContext, fileStorageManager)
        audioPlayerManager = AudioPlayerManager(applicationContext)
        securityPreferences = SecurityPreferences(applicationContext)
        uiPreferences = UiPreferences(applicationContext)
        resurfacePreferences = ResurfacePreferences(applicationContext)
        securityManager = SecurityManager(applicationContext)
        backupManager = BackupManager(applicationContext, database)
        p2pSyncManager = P2PSyncManager.Instance.get(applicationContext)
        reminderScheduler = ReminderScheduler(applicationContext)

        // Not on recreation (rotation…): the notification's item was already opened
        if (savedInstanceState == null) handleOpenItemIntent(intent)

        // Observe lock state to apply FLAG_SECURE for privacy
        lifecycleScope.launch {
            securityPreferences.isLockEnabledFlow.collect { isLockEnabled ->
                if (isLockEnabled) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }

        // Refresh the in-app browser's ad-block list in the background every three months
        lifecycleScope.launch { AdBlockListUpdater(applicationContext).updateIfStale() }

        setContent {
            // Wait for the stored theme (a few ms) so the first frame doesn't flash the other one
            val themeMode = mainViewModel.themeMode.collectAsState().value ?: return@setContent
            val accentColor = mainViewModel.accentColor.collectAsState().value ?: return@setContent
            val openItemId = pendingOpenItemId.collectAsState().value
            val addType = pendingAddType.collectAsState().value
            PaperclipTheme(themeMode = themeMode, accentColor = accentColor) {
                PaperclipAppNav(
                    pendingOpenItemId = openItemId,
                    onPendingOpenItemHandled = { pendingOpenItemId.value = null },
                    pendingAddType = addType,
                    onPendingAddHandled = { pendingAddType.value = null },
                    pendingShareImport = pendingShareImport.collectAsState().value,
                    onShareImportHandled = {
                        // The copy made by ImportFileActivity is no longer needed
                        pendingShareImport.value?.path?.let(::File)
                            ?.takeIf { it.parentFile == ImportFileActivity.incomingDir(this) }
                            ?.delete()
                        pendingShareImport.value = null
                    },
                    repository = repository,
                    mainViewModel = mainViewModel,
                    addEditViewModel = addEditViewModel,
                    audioPlayerManager = audioPlayerManager,
                    securityManager = securityManager,
                    securityPreferences = securityPreferences,
                    p2pSyncManager = p2pSyncManager,
                    onExportBackupClick = { startExportBackup() },
                    onImportBackupClick = { startImportBackup() }
                )
                pendingBackupPassword.collectAsState().value?.let { request ->
                    RestorePasswordDialog(
                        wrong = request.wrong,
                        onConfirm = { password ->
                            pendingBackupPassword.value = null
                            lifecycleScope.launch { restoreBackup(request.uri, password, asked = true) }
                        },
                        onDismiss = { pendingBackupPassword.value = null }
                    )
                }
            }
        }
    }

    private fun startExportBackup() {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val fileName = "paperclip_backup_$timeStamp.paperclip"
        exportBackupLauncher.launch(fileName)
    }

    private fun startImportBackup() {
        importBackupLauncher.launch(arrayOf("*/*"))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenItemIntent(intent)
    }

    private fun handleOpenItemIntent(intent: Intent?) {
        // Reopened from recents: the old notification intent comes back, the item was already shown
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val itemId = intent.getLongExtra(EXTRA_OPEN_ITEM_ID, 0L)
        if (itemId != 0L) {
            pendingOpenItemId.value = itemId
            intent.removeExtra(EXTRA_OPEN_ITEM_ID)
        }
        intent.getStringExtra(EXTRA_WIDGET_ADD)?.let {
            pendingAddType.value = it
            intent.removeExtra(EXTRA_WIDGET_ADD)
        }
        // A shared .paperclip file: opened ("Apri con") or sent to the app from the share sheet,
        // directly (its type kept) or through ImportFileActivity, which already copied it
        val sharedFile = intent.getStringExtra(EXTRA_SHARE_FILE)?.let { Uri.fromFile(File(it)) } ?: when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        intent.removeExtra(EXTRA_SHARE_FILE)
        if (sharedFile != null) {
            pendingShareImport.value = sharedFile
            // Handled: recreating the activity must not import it again
            intent.action = Intent.ACTION_MAIN
        }
    }

    override fun onStart() {
        super.onStart()
        // "Con l'app aperta": the paired devices can reach this one while it is on screen
        AutoSync.setAppVisible(true)
        // Locked from the widget's lock button while the app was in the background
        if (WidgetUnlock.consumeAppLockRequest(this)) securityManager.markUnlocked(false)
        // Unlocked from the home screen widget: the app opens without asking again (WidgetUnlock).
        // Set before the first frame, so a cold start goes straight past the lock screen
        if (WidgetUnlock.isUnlocked(this)) securityManager.markUnlocked(true)
        // Reminders of items brought by a sync or a backup restore get their alarms here
        lifecycleScope.launch { reminderScheduler.rescheduleAll(repository) }
        mainViewModel.purgeExpiredTrash()
        lifecycleScope.launch {
            val timeout = securityPreferences.lockTimeoutSecondsFlow.first()
            if (securityManager.shouldLockOnReturn(timeout)) {
                securityManager.markUnlocked(WidgetUnlock.isUnlocked(this@MainActivity))
            }
        }
    }

    override fun onStop() {
        super.onStop()
        AutoSync.setAppVisible(false)
        securityManager.onAppBackgrounded()
        PrivateItems.lock()
    }

    override fun onDestroy() {
        super.onDestroy()
        audioPlayerManager.stopAudio()
    }

    companion object {
        const val EXTRA_OPEN_ITEM_ID = "com.project.paperclip.extra.OPEN_ITEM_ID"
        /** From the home screen widget: opens the editor for a new item of this type. */
        const val EXTRA_WIDGET_ADD = "com.project.paperclip.extra.WIDGET_ADD"
        /** [EXTRA_WIDGET_ADD] value that opens the type selection instead. */
        const val WIDGET_ADD_ANY = "ANY"
        /** [EXTRA_WIDGET_ADD] value from the launcher shortcut: a PDF from the document scanner. */
        const val ADD_SCAN = "SCAN"
        /** Path of a received .paperclip file, copied by ImportFileActivity, to import. */
        const val EXTRA_SHARE_FILE = "com.project.paperclip.extra.SHARE_FILE"
    }
}
