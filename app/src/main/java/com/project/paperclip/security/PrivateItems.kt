package com.project.paperclip.security

import android.app.KeyguardManager
import android.content.Context
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Private items (`ArchiveItem.isPrivate`): their content shows only after the device's screen
 * lock (fingerprint, face, or the device PIN/pattern), asked again even when the app itself is
 * unlocked. One unlock reveals all of them until the app leaves the screen
 * (`MainActivity.onStop` calls [lock]). Process-wide, like the app's own lock state.
 */
object PrivateItems {

    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    fun lock() {
        _unlocked.value = false
    }

    /** Whether the device has a screen lock to protect private items with. */
    fun isProtected(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /**
     * Asks for the screen lock, then reveals private items. Without a screen lock on the device
     * there is nothing to ask: they are revealed, with a warning.
     */
    fun unlock(activity: FragmentActivity, onUnlocked: () -> Unit = {}) {
        if (_unlocked.value) {
            onUnlocked()
            return
        }
        val canAsk = BiometricManager.from(activity).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) ==
            BiometricManager.BIOMETRIC_SUCCESS
        if (!canAsk || !isProtected(activity)) {
            Toast.makeText(activity, "Nessun blocco schermo sul dispositivo: gli elementi privati non sono protetti", Toast.LENGTH_LONG).show()
            _unlocked.value = true
            onUnlocked()
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    _unlocked.value = true
                    onUnlocked()
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Elementi privati")
                .setSubtitle("Sblocca per vedere gli elementi privati")
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build()
        )
    }
}
