package com.project.paperclip.sharing

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/** Hands a file made by [SharePackage] or [HtmlPage] to the system share sheet. */
object ShareActions {

    /** [make] builds the file; any failure is reported with a toast. */
    suspend fun share(context: Context, mimeType: String, chooserTitle: String, make: suspend () -> File) {
        val file = try {
            make()
        } catch (e: Exception) {
            Log.w("ShareActions", "Share file not created", e)
            Toast.makeText(context, "Impossibile preparare il file da condividere", Toast.LENGTH_LONG).show()
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Lets the share sheet show a preview and grant access to the target
        send.clipData = ClipData.newRawUri(file.name, uri)
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }
}
