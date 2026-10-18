package com.project.paperclip.ui.lock

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.project.paperclip.security.SecurityManager
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.ui.components.readableWidth

@Composable
fun LockScreen(
    securityManager: SecurityManager,
    securityPreferences: SecurityPreferences,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var isBiometricEnabled by remember { mutableStateOf(true) }

    BackHandler {
        activity?.finish()
    }

    LaunchedEffect(Unit) {
        securityPreferences.isBiometricEnabledFlow.collect { enabled ->
            isBiometricEnabled = enabled
            if (enabled && securityManager.canUseBiometrics() && context is FragmentActivity) {
                securityManager.showBiometricPrompt(
                    activity = context,
                    onSuccess = { onUnlocked() },
                    onError = { /* Allow fallback to PIN keypad */ }
                )
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .readableWidth(maxWidth = 480.dp)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Paperclip Bloccato",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (isBiometricEnabled && securityManager.canUseBiometrics()) "Usa l'impronta digitale o inserisci il PIN" else "Inserisci il PIN per accedere",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            PinEntry(securityManager, securityPreferences, onUnlocked)
        }
    }
}

/**
 * PIN dots, error and keypad, with the fingerprint key: the lock screen's entry, also shown over
 * the home screen to unlock the widget (`WidgetUnlockActivity`).
 */
@Composable
fun PinEntry(
    securityManager: SecurityManager,
    securityPreferences: SecurityPreferences,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val expectedPinHash by securityPreferences.pinHashFlow.collectAsState(initial = null)

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // PIN Dots Display
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(4) { index ->
                val isFilled = index < pinInput.length
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(
                            if (isFilled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        )
                )
            }
        }

        if (!errorMessage.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = errorMessage!!,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(32.dp))

        // Keypad Grid (1 to 9, Biometric, 0, Backspace)
        val keypad = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("BIO", "0", "DEL")
        )

        keypad.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                row.forEach { key ->
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(
                                if (key == "BIO" || key == "DEL") MaterialTheme.colorScheme.surfaceVariant
                                else MaterialTheme.colorScheme.surface
                            )
                            .clickable {
                                errorMessage = null
                                when (key) {
                                    "DEL" -> {
                                        if (pinInput.isNotEmpty()) pinInput = pinInput.dropLast(1)
                                    }
                                    "BIO" -> {
                                        if (securityManager.canUseBiometrics() && context is FragmentActivity) {
                                            securityManager.showBiometricPrompt(
                                                activity = context,
                                                onSuccess = { onUnlocked() },
                                                onError = { msg -> errorMessage = msg }
                                            )
                                        }
                                    }
                                    else -> {
                                        if (pinInput.length < 4) {
                                            pinInput += key
                                            if (pinInput.length == 4) {
                                                val hash = securityPreferences.hashPin(pinInput)
                                                // A null hash (not loaded yet) never matches, so it can't unlock
                                                if (hash == expectedPinHash) {
                                                    securityManager.markUnlocked(true)
                                                    onUnlocked()
                                                } else {
                                                    errorMessage = "PIN Errato"
                                                    pinInput = ""
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        when (key) {
                            "BIO" -> Icon(Icons.Default.Fingerprint, contentDescription = "Biometria", tint = MaterialTheme.colorScheme.primary)
                            "DEL" -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Cancella")
                            else -> Text(key, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }
            }
        }
    }
}
