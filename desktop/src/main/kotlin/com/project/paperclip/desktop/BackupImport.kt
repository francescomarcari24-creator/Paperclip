package com.project.paperclip.desktop

import com.project.paperclip.backup.BackupCrypto
import com.project.paperclip.desktop.backup.BackupArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Restores a backup made by the phone (or by this app) into the desktop archive. */
object BackupImport {

    sealed interface Result {
        data class Success(val items: Int) : Result
        data object PasswordNeeded : Result
        data object WrongPassword : Result
        data class Failed(val message: String) : Result
    }

    suspend fun isEncrypted(file: File): Boolean = withContext(Dispatchers.IO) {
        runCatching { BackupArchive.isEncrypted(file.inputStream()) }.getOrDefault(false)
    }

    suspend fun import(file: File, password: CharArray?): Result = withContext(Dispatchers.IO) {
        val encrypted = isEncrypted(file)
        if (encrypted && password == null) return@withContext Result.PasswordNeeded
        try {
            val database = DesktopStorage.database
            val mediaDir = DesktopStorage.mediaDir
            val payload = BackupArchive.read(file.inputStream(), password.takeIf { encrypted }, mediaDir)
                ?: return@withContext Result.Failed("Il file non è un backup di Paperclip")
            BackupArchive.restore(database, payload, mediaDir) { block -> database.inTransaction(block) }
            Result.Success(payload.items.size)
        } catch (_: BackupCrypto.WrongPasswordException) {
            Result.WrongPassword
        } catch (e: Exception) {
            e.printStackTrace()
            Result.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            password?.fill(' ')
        }
    }
}
