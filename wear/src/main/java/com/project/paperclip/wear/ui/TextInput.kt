package com.project.paperclip.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text

/**
 * Text entry on the watch: returns a function that opens a full-screen field with a label; the
 * system keyboard (with its voice dictation) writes into it, and the trimmed, non-empty text is
 * passed to [onText].
 *
 * An in-app field rather than the RemoteInput activity: on Samsung watches the keyboard's
 * RemoteInput screen returned an empty result whatever was typed.
 */
@Composable
fun rememberTextInput(onText: (String) -> Unit): (label: String) -> Unit {
    val currentOnText by rememberUpdatedState(onText)
    var label by remember { mutableStateOf<String?>(null) }

    label?.let { current ->
        TextEntryDialog(
            label = current,
            onDone = { text ->
                label = null
                text.trim().takeIf { it.isNotEmpty() }?.let(currentOnText)
            },
            onDismiss = { label = null }
        )
    }
    return { label = it }
}

@Composable
private fun TextEntryDialog(label: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    // Focusing the field opens the keyboard right away
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    // Not dismissed by "back": the Samsung keyboard's confirm key closes the keyboard with a back
    // event, which would throw the text away. The screen closes with Salva or Annulla
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { onDone(text) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .focusRequester(focusRequester)
                )
                Button(onClick = { onDone(text) }, enabled = text.isNotBlank(), label = { Text("Salva") })
                FilledTonalButton(onClick = onDismiss, label = { Text("Annulla") })
            }
        }
    }
}
