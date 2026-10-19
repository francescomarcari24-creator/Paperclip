package com.project.paperclip.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.project.paperclip.backup.BackupPassword

/** "Proteggi i backup con una password": on/off and change, for manual and automatic backups. */
@Composable
fun BackupPasswordCard() {
    val context = LocalContext.current
    val isSet by BackupPassword.isSet.collectAsState()
    LaunchedEffect(Unit) { BackupPassword.refresh(context) }
    var showSetDialog by remember { mutableStateOf(false) }
    var showDisableDialog by remember { mutableStateOf(false) }
    val enabled = isSet == true

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.EnhancedEncryption, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Proteggi i backup con una password", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "I backup, anche quelli automatici, vengono cifrati: senza la password non si possono aprire né ripristinare.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = enabled,
                    enabled = isSet != null,
                    onCheckedChange = { on -> if (on) showSetDialog = true else showDisableDialog = true }
                )
            }
            if (enabled) {
                TextButton(onClick = { showSetDialog = true }) { Text("Cambia password") }
            }
        }
    }

    if (showSetDialog) {
        SetBackupPasswordDialog(
            changing = enabled,
            onConfirm = { password ->
                BackupPassword.set(context, password)
                password.fill(' ')
                showSetDialog = false
                Toast.makeText(context, "I prossimi backup saranno protetti dalla password", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showSetDialog = false }
        )
    }

    if (showDisableDialog) {
        AlertDialog(
            onDismissRequest = { showDisableDialog = false },
            title = { Text("Togliere la password?") },
            text = { Text("I prossimi backup non saranno cifrati. Quelli già fatti restano protetti dalla password di allora.") },
            confirmButton = {
                TextButton(onClick = {
                    BackupPassword.clear(context)
                    showDisableDialog = false
                }) { Text("Togli") }
            },
            dismissButton = { TextButton(onClick = { showDisableDialog = false }) { Text("Annulla") } }
        )
    }
}

@Composable
private fun SetBackupPasswordDialog(changing: Boolean, onConfirm: (CharArray) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (changing) "Nuova password dei backup" else "Password dei backup") },
        text = {
            Column {
                Text(
                    "Annotala in un posto sicuro: se la perdi, i backup cifrati non si possono recuperare.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                PasswordField(value = password, onValueChange = { password = it; error = null }, label = "Password")
                Spacer(modifier = Modifier.height(8.dp))
                PasswordField(value = confirm, onValueChange = { confirm = it; error = null }, label = "Ripeti la password")
                error?.let {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    password.length < BackupPassword.MIN_LENGTH -> "Almeno ${BackupPassword.MIN_LENGTH} caratteri"
                    password != confirm -> "Le password non coincidono"
                    else -> null
                }
                if (error == null) onConfirm(password.toCharArray())
            }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

/** Asks the password of a protected backup being restored. [wrong]: the last one didn't open it. */
@Composable
fun RestorePasswordDialog(wrong: Boolean, onConfirm: (CharArray) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Backup protetto") },
        text = {
            Column {
                Text("Inserisci la password con cui è stato creato questo backup.", style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(12.dp))
                PasswordField(value = password, onValueChange = { password = it }, label = "Password")
                if (wrong) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Password errata", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password.toCharArray()) }, enabled = password.isNotEmpty()) { Text("Ripristina") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

@Composable
private fun PasswordField(value: String, onValueChange: (String) -> Unit, label: String) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (visible) "Nascondi password" else "Mostra password"
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}
