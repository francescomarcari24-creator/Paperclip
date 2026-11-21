package com.project.paperclip.desktop

import com.sun.jna.platform.win32.Crypt32Util
import java.util.Base64

/**
 * Secrets kept on disk (pairing keys, the backup password), encrypted with the Windows login of
 * the user (DPAPI): copied to another account or PC, the file is useless. Elsewhere (tests on
 * other systems) they are stored as they are.
 */
object Secrets {
    private val windows = System.getProperty("os.name").startsWith("Windows")

    fun protect(secret: String): String =
        if (windows) "dpapi:" + Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(secret.toByteArray(Charsets.UTF_8)))
        else "plain:$secret"

    fun unprotect(value: String): String = when {
        value.startsWith("dpapi:") -> String(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(value.removePrefix("dpapi:"))), Charsets.UTF_8)
        else -> value.removePrefix("plain:")
    }
}
