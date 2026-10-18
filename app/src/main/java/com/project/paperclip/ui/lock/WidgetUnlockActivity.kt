package com.project.paperclip.ui.lock

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.security.SecurityManager
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.security.WidgetUnlock
import com.project.paperclip.ui.theme.PaperclipTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Unlocks the PIN-locked home screen widget without opening the app: a transparent window over
 * the home screen with the fingerprint prompt, or a card with the PIN keypad. Closes itself once
 * done, leaving the user on the home screen.
 */
class WidgetUnlockActivity : FragmentActivity() {

    /** The keypad card: shown without biometrics, or when the prompt is set aside ("Usa PIN"). */
    private val showPin = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // As in the app with the lock on: no screenshots or recents thumbnail of the keypad
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        val securityPreferences = SecurityPreferences(applicationContext)
        val securityManager = SecurityManager(applicationContext)
        val uiPreferences = UiPreferences(applicationContext)

        lifecycleScope.launch {
            // The lock may have been turned off since the widget was drawn: nothing to unlock
            if (!securityPreferences.isLockEnabledFlow.first()) {
                finish()
                return@launch
            }
            val biometrics = securityPreferences.isBiometricEnabledFlow.first() && securityManager.canUseBiometrics()
            if (savedInstanceState == null && biometrics) {
                securityManager.showBiometricPrompt(
                    activity = this@WidgetUnlockActivity,
                    onSuccess = ::onUnlocked,
                    onError = { showPin.value = true }
                )
            } else {
                showPin.value = true
            }
        }

        setContent {
            val themeMode = uiPreferences.themeModeFlow.collectAsState(initial = null).value ?: return@setContent
            val accentColor = uiPreferences.accentColorFlow.collectAsState(initial = null).value ?: return@setContent
            val pinVisible by showPin.collectAsState()
            if (!pinVisible) return@setContent
            PaperclipTheme(themeMode = themeMode, accentColor = accentColor) {
                // Tapping outside the card gives up, like a dialog
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        // Swallows taps on the card's empty areas, which would close it
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Sblocca il widget",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Spacer(Modifier.height(24.dp))
                            PinEntry(securityManager, securityPreferences, onUnlocked = ::onUnlocked)
                        }
                    }
                }
            }
        }
    }

    private fun onUnlocked() {
        lifecycleScope.launch {
            WidgetUnlock.unlock(applicationContext)
            finish()
        }
    }
}
