package com.project.paperclip.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.util.BackupManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private val Context.backupDataStore: DataStore<Preferences> by preferencesDataStore(name = "auto_backup")

/**
 * Automatic backups into a folder the user picks (on the device, or one a cloud app syncs):
 * the same file as the manual export, written periodically by WorkManager, even with the app
 * closed. Only the newest [KEEP_FILES] automatic backups are kept in the folder.
 */
class AutoBackup(context: Context) {

    private val appContext = context.applicationContext

    data class State(
        val enabled: Boolean,
        /** Tree URI of the chosen folder, with a persisted permission. */
        val folderUri: String?,
        val intervalDays: Int,
        val lastSuccessAt: Long?,
        /** Message of the last failure, cleared by the next success. */
        val lastError: String?
    )

    val stateFlow: Flow<State> = appContext.backupDataStore.data.map { prefs ->
        State(
            enabled = prefs[KEY_ENABLED] ?: false,
            folderUri = prefs[KEY_FOLDER],
            intervalDays = prefs[KEY_INTERVAL_DAYS] ?: 1,
            lastSuccessAt = prefs[KEY_LAST_SUCCESS],
            lastError = prefs[KEY_LAST_ERROR]
        )
    }

    /** True while a backup is being written. */
    val isRunningFlow: Flow<Boolean> = WorkManager.getInstance(appContext)
        .getWorkInfosFlow(WorkQuery.fromUniqueWorkNames(WORK_PERIODIC, WORK_NOW))
        .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING } }

    /** Uses [treeUri] (from the folder picker) for the next backups, keeping access to it. */
    suspend fun setFolder(treeUri: Uri) {
        appContext.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        appContext.backupDataStore.edit {
            it[KEY_FOLDER] = treeUri.toString()
            it.remove(KEY_LAST_ERROR)
        }
        reschedule()
    }

    suspend fun setEnabled(enabled: Boolean) {
        appContext.backupDataStore.edit { it[KEY_ENABLED] = enabled }
        reschedule()
    }

    suspend fun setIntervalDays(days: Int) {
        appContext.backupDataStore.edit { it[KEY_INTERVAL_DAYS] = days }
        reschedule()
    }

    /** Writes a backup now, in the background. */
    fun runNow() {
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            WORK_NOW,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AutoBackupWorker>().build()
        )
    }

    private suspend fun reschedule() {
        val state = stateFlow.first()
        val workManager = WorkManager.getInstance(appContext)
        if (!state.enabled || state.folderUri == null) {
            workManager.cancelUniqueWork(WORK_PERIODIC)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(state.intervalDays.toLong(), TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .setRequiresStorageNotLow(true)
                    .build()
            )
            // The first one a little later, not while the user is still in the settings
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Writes one backup into the chosen folder and removes the oldest automatic ones. */
    internal suspend fun writeBackup() {
        val folder = stateFlow.first().folderUri?.toUri() ?: return
        val resolver = appContext.contentResolver
        val result = runCatching {
            val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val name = FILE_PREFIX + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + FILE_SUFFIX
            // Generic type: with application/zip some providers would append ".zip" to the name
            val document = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)
                ?: error("Impossibile creare il file nella cartella")
            val ok = BackupManager(appContext, PaperclipDatabase.getDatabase(appContext)).exportBackup(document)
            if (!ok) {
                runCatching { DocumentsContract.deleteDocument(resolver, document) }
                error("Scrittura del backup non riuscita")
            }
            removeOldBackups(folder)
        }
        appContext.backupDataStore.edit { prefs ->
            result
                .onSuccess {
                    prefs[KEY_LAST_SUCCESS] = System.currentTimeMillis()
                    prefs.remove(KEY_LAST_ERROR)
                }
                .onFailure { e ->
                    // Usually the folder was deleted or its permission revoked
                    prefs[KEY_LAST_ERROR] = when (e) {
                        is SecurityException -> "Cartella non più accessibile: sceglila di nuovo"
                        else -> e.message ?: "Errore sconosciuto"
                    }
                }
        }
    }

    private fun removeOldBackups(folder: Uri) {
        val resolver = appContext.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val backups = mutableListOf<Pair<String, String>>()
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                if (name.startsWith(FILE_PREFIX) && name.endsWith(FILE_SUFFIX)) backups += cursor.getString(0) to name
            }
        }
        // The timestamp in the name sorts them by date
        backups.sortedByDescending { it.second }.drop(KEEP_FILES).forEach { (documentId, _) ->
            runCatching {
                DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(folder, documentId))
            }
        }
    }

    companion object {
        const val KEEP_FILES = 3
        private const val FILE_PREFIX = "paperclip_auto_"
        private const val FILE_SUFFIX = ".paperclip"
        private const val WORK_PERIODIC = "auto_backup"
        private const val WORK_NOW = "auto_backup_now"
        private val KEY_ENABLED = booleanPreferencesKey("enabled")
        private val KEY_FOLDER = stringPreferencesKey("folder_uri")
        private val KEY_INTERVAL_DAYS = intPreferencesKey("interval_days")
        private val KEY_LAST_SUCCESS = longPreferencesKey("last_success_at")
        private val KEY_LAST_ERROR = stringPreferencesKey("last_error")

        /** Readable name of the folder, from its tree URI (e.g. "Documents/Paperclip"). */
        fun folderLabel(folderUri: String): String = runCatching {
            val documentId = DocumentsContract.getTreeDocumentId(folderUri.toUri())
            documentId.substringAfter(':').ifEmpty { "Memoria interna" }
        }.getOrDefault(folderUri)
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        AutoBackup(applicationContext).writeBackup()
        // A failure is recorded and shown in the settings; the next period tries again
        return Result.success()
    }
}
