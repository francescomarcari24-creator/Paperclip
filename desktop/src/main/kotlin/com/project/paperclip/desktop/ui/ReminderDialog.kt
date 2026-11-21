package com.project.paperclip.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.desktop.reminder.ReminderTimes
import java.time.LocalTime

/**
 * The phone's reminder dialog (ui/detail/ReminderDialog.kt), as it is.
 *
 * Alarm-clock style reminder picker: a time and the weekdays it repeats on (none: it fires once).
 * [onRemove] is null when the item has no reminder yet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(
    initialMinutes: Int?,
    initialDays: Int,
    onConfirm: (minutes: Int, days: Int) -> Unit,
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    // A new reminder starts at the next full hour
    val start = initialMinutes ?: ((LocalTime.now().hour + 1) % 24 * 60)
    val timeState = rememberTimePickerState(initialHour = start / 60, initialMinute = start % 60, is24Hour = true)
    var days by remember { mutableIntStateOf(initialDays) }
    val minutes = timeState.hour * 60 + timeState.minute

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Promemoria") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                TimePicker(state = timeState)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ReminderTimes.DAY_INITIALS.forEachIndexed { index, label ->
                        val bit = 1 shl index
                        DayToggle(
                            label = label,
                            selected = days and bit != 0,
                            onClick = { days = days xor bit }
                        )
                    }
                }
                Text(
                    text = ReminderTimes.describe(minutes, days),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(minutes, days) }) { Text("Salva") }
        },
        dismissButton = {
            Row {
                if (onRemove != null) {
                    TextButton(onClick = onRemove) {
                        Text("Rimuovi", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Annulla") }
            }
        }
    )
}

@Composable
private fun DayToggle(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .then(
                if (selected) Modifier.background(colors.primary)
                else Modifier.border(1.dp, colors.outline, CircleShape)
            )
            .clickable(role = Role.Checkbox, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) colors.onPrimary else colors.onSurface,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            style = MaterialTheme.typography.labelLarge
        )
    }
}
