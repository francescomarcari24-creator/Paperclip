package com.project.paperclip.ui.share

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.project.paperclip.sharing.SharePackage
import com.project.paperclip.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Receives generic files ("Apri con", share sheet): chats pass a `.paperclip` file on as a plain
 * binary, so the app has to accept those and look inside. Invisible: anything that is not a
 * Paperclip file gets a short message and the app doesn't open. The file is copied first,
 * because the access granted by the other app ends with this activity.
 *
 * Can be turned off in the settings ([setEnabled]), so the app stops showing up for every file.
 */
class ImportFileActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (source == null || savedInstanceState != null) {
            finish()
            return
        }
        lifecycleScope.launch {
            val copy = withContext(Dispatchers.IO) { copyToCache(source) }
            val kind = copy?.let { withContext(Dispatchers.IO) { SharePackage(this@ImportFileActivity).inspect(it) } }
            when (kind) {
                SharePackage.Kind.SHARE -> startActivity(
                    Intent(this@ImportFileActivity, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_SHARE_FILE, copy!!.absolutePath)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                SharePackage.Kind.BACKUP -> {
                    copy!!.delete()
                    Toast.makeText(this@ImportFileActivity, "È un backup di Paperclip: ripristinalo da Impostazioni → Backup e Ripristino Dati", Toast.LENGTH_LONG).show()
                }
                else -> {
                    copy?.delete()
                    Toast.makeText(this@ImportFileActivity, "Questo file non è un file di Paperclip", Toast.LENGTH_SHORT).show()
                }
            }
            finish()
        }
    }

    private fun copyToCache(source: Uri): File? = try {
        val dir = incomingDir(this).apply { mkdirs() }
        // Leftovers of imports that never finished
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > STALE_MS }?.forEach { it.delete() }
        val target = File(dir, UUID.randomUUID().toString() + SharePackage.EXTENSION)
        contentResolver.openInputStream(source)?.use { input -> target.outputStream().use { input.copyTo(it) } }
        target.takeIf { it.isFile }
    } catch (e: Exception) {
        Log.w("ImportFileActivity", "Received file not copied", e)
        null
    }

    companion object {
        private const val STALE_MS = 24 * 60 * 60 * 1000L

        /** Where received files wait to be imported; MainActivity deletes them once handled. */
        fun incomingDir(context: Context) = File(context.cacheDir, "incoming")

        fun isEnabled(context: Context): Boolean =
            context.packageManager.getComponentEnabledSetting(ComponentName(context, ImportFileActivity::class.java)) !=
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED

        /** Whether the app offers to open generic files at all. */
        fun setEnabled(context: Context, enabled: Boolean) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, ImportFileActivity::class.java),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}
