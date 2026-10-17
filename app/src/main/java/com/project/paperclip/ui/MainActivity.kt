package com.project.paperclip.ui

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.security.SecurityManager
import com.project.paperclip.security.SecurityPreferences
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
    private lateinit var securityManager: SecurityManager
    private lateinit var backupManager: BackupManager
    private lateinit var p2pSyncManager: P2PSyncManager

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(repository, fileStorageManager, uiPreferences)
    }

    private val addEditViewModel: AddEditViewModel by viewModels {
        AddEditViewModel.Factory(repository, fileStorageManager, audioRecorderManager, audioPlayerManager)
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

    // Import Launcher
    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                Toast.makeText(this@MainActivity, "Ripristino backup in corso...", Toast.LENGTH_SHORT).show()
                val success = backupManager.importBackup(uri)
                if (success) {
                    Toast.makeText(this@MainActivity, "Backup ripristinato con successo!", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this@MainActivity, "Errore o file di backup non valido", Toast.LENGTH_SHORT).show()
                }
            }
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
        securityManager = SecurityManager(applicationContext)
        backupManager = BackupManager(applicationContext, database)
        p2pSyncManager = P2PSyncManager(applicationContext, database)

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
            PaperclipTheme(themeMode = themeMode) {
                PaperclipAppNav(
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

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            val timeout = securityPreferences.lockTimeoutSecondsFlow.first()
            if (securityManager.shouldLockOnReturn(timeout)) {
                securityManager.markUnlocked(false)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        securityManager.onAppBackgrounded()
    }

    override fun onDestroy() {
        super.onDestroy()
        audioPlayerManager.stopAudio()
    }
}
