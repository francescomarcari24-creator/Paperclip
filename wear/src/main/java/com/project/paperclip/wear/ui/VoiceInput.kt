package com.project.paperclip.wear.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * Dictation on the watch: returns a function that opens the system speech recognizer with a
 * prompt, and passes the recognized, trimmed, non-empty text to [onText]. [onUnavailable] is
 * called when the watch has no recognizer, so the caller can fall back to the keyboard.
 */
@Composable
fun rememberVoiceInput(onText: (String) -> Unit, onUnavailable: (prompt: String) -> Unit): (prompt: String) -> Unit {
    val currentOnText by rememberUpdatedState(onText)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?.let(currentOnText)
    }
    return { prompt ->
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        try {
            launcher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            currentOnUnavailable(prompt)
        }
    }
}
