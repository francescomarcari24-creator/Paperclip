package com.project.paperclip.wear.ui

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import androidx.wear.compose.material3.TimePickerType
import com.project.paperclip.wear.PhoneClient
import kotlinx.coroutines.launch
import java.time.LocalTime

private val DAY_NAMES = listOf("Lunedì", "Martedì", "Mercoledì", "Giovedì", "Venerdì", "Sabato", "Domenica")

/**
 * The item's reminder, as on the phone: a time and the weekdays it repeats on (none: once).
 * Saved on the phone, which schedules the notification.
 */
@Composable
fun ReminderScreen(itemId: Long, phoneClient: PhoneClient, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var hasReminder by remember { mutableStateOf(false) }
    // A new reminder starts at the next full hour, like on the phone
    var minutes by remember { mutableIntStateOf((LocalTime.now().hour + 1) % 24 * 60) }
    var days by remember { mutableIntStateOf(0) }
    var pickingTime by remember { mutableStateOf(false) }

    LaunchedEffect(itemId) {
        phoneClient.loadItem(itemId)?.let { item ->
            item.reminderMinutes?.let { minutes = it; hasReminder = true }
            days = item.reminderDays
        }
        loaded = true
    }

    fun save(newMinutes: Int?) {
        scope.launch {
            val ok = phoneClient.update(itemId, "reminder") {
                put("minutes", newMinutes ?: org.json.JSONObject.NULL)
                put("days", days)
            }
            if (ok) {
                Toast.makeText(
                    context,
                    if (newMinutes == null) "Promemoria rimosso" else "Promemoria: " + describeReminder(newMinutes, days).lowercase(),
                    Toast.LENGTH_SHORT
                ).show()
                onDone()
            } else {
                Toast.makeText(context, "Telefono non raggiungibile", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (pickingTime) {
        TimePicker(
            initialTime = LocalTime.of(minutes / 60, minutes % 60),
            onTimePicked = { time ->
                minutes = time.hour * 60 + time.minute
                pickingTime = false
            },
            timePickerType = TimePickerType.HoursMinutes24H
        )
        return
    }

    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        if (!loaded) {
            CenteredMessage { CircularProgressIndicator() }
            return@ScreenScaffold
        }
        TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text("Promemoria") } }
            item {
                FilledTonalButton(
                    onClick = { pickingTime = true },
                    label = { Text("Orario") },
                    secondaryLabel = { Text("%02d:%02d".format(minutes / 60, minutes % 60)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Text(
                    "Ripeti nei giorni (nessuno: una volta sola)",
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            DAY_NAMES.forEachIndexed { index, name ->
                item {
                    val bit = 1 shl index
                    CheckboxButton(
                        checked = days and bit != 0,
                        onCheckedChange = { days = days xor bit },
                        label = { Text(name) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            item {
                Text(
                    describeReminder(minutes, days),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Button(
                    onClick = { save(minutes) },
                    icon = { Icon(Icons.Default.Notifications, contentDescription = null) },
                    label = { Text("Salva") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (hasReminder) {
                item {
                    FilledTonalButton(
                        onClick = { save(null) },
                        icon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        label = { Text("Rimuovi") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** Same wording as the phone's `ReminderScheduler.describe`. */
fun describeReminder(minutes: Int, days: Int): String {
    val time = "%02d:%02d".format(minutes / 60, minutes % 60)
    val whenText = when (days) {
        0 -> if (LocalTime.of(minutes / 60, minutes % 60).isAfter(LocalTime.now())) "Oggi" else "Domani"
        0b1111111 -> "Ogni giorno"
        else -> DAY_NAMES.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ") { it.take(3) }
    }
    return "$whenText alle $time"
}
