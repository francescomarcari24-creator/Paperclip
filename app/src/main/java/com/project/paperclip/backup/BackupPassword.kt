package com.project.paperclip.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The password that protects backups (manual and automatic), set in the settings. The automatic
 * backup runs with the app closed, so it must be kept on the device: it is stored encrypted with
 * a key of the Android Keystore, which never leaves the device. Restored on another phone (system
 * backup of the app data), the stored value can't be opened and counts as not set.
 */
object BackupPassword {

    private val _isSet = MutableStateFlow<Boolean?>(null)

    /** Whether backups are protected; null until first read. */
    val isSet: StateFlow<Boolean?> = _isSet.asStateFlow()

    fun refresh(context: Context) {
        _isSet.value = get(context) != null
    }

    /** The stored password, or null when backups are not protected. */
    fun get(context: Context): CharArray? {
        val stored = prefs(context).getString(KEY_PASSWORD, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
            val plain = cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
            Charsets.UTF_8.decode(ByteBuffer.wrap(plain)).let { buffer -> CharArray(buffer.remaining()).also { buffer.get(it) } }
                .also { plain.fill(0) }
        }.getOrNull()
    }

    fun set(context: Context, password: CharArray) {
        val plain = Charsets.UTF_8.encode(CharBuffer.wrap(password)).let { buffer ->
            ByteArray(buffer.remaining()).also { buffer.get(it) }
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(plain)
        plain.fill(0)
        prefs(context).edit { putString(KEY_PASSWORD, Base64.encodeToString(sealed, Base64.NO_WRAP)) }
        _isSet.value = true
    }

    fun clear(context: Context) {
        prefs(context).edit { remove(KEY_PASSWORD) }
        _isSet.value = false
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    /** Fewer characters than this are refused in the settings. */
    const val MIN_LENGTH = 6

    private const val PREFS = "backup_encryption"
    private const val KEY_PASSWORD = "password"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "paperclip_backup_password"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
}
