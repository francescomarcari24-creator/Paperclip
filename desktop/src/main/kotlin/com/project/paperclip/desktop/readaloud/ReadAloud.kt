package com.project.paperclip.desktop.readaloud

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Read aloud on the PC (phone: `readaloud/ReadAloud`): the text is spoken by Windows' own voices
 * (System.Speech, through Windows PowerShell), in Italian or English as guessed from its common
 * words, like the phone. One text at a time; [stop] ends it.
 */
object ReadAloud {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The item being read, or null. */
    private val _speaking = MutableStateFlow<Long?>(null)
    val speaking: StateFlow<Long?> = _speaking.asStateFlow()

    @Volatile private var process: Process? = null

    private val SCRIPT = """
        Add-Type -AssemblyName System.Speech
        ${'$'}s = New-Object System.Speech.Synthesis.SpeechSynthesizer
        ${'$'}v = ${'$'}s.GetInstalledVoices() | Where-Object { ${'$'}_.Enabled -and ${'$'}_.VoiceInfo.Culture.Name -like (${'$'}env:PAPERCLIP_LANG + '*') } | Select-Object -First 1
        if (${'$'}v) { ${'$'}s.SelectVoice(${'$'}v.VoiceInfo.Name) }
        ${'$'}s.Speak((Get-Content -LiteralPath ${'$'}env:PAPERCLIP_TEXT -Raw -Encoding UTF8))
    """.trimIndent()

    fun speak(itemId: Long, text: String) {
        stop()
        if (text.isBlank()) return
        _speaking.value = itemId
        scope.launch {
            val file = File.createTempFile("paperclip-read", ".txt")
            try {
                file.writeText(text, Charsets.UTF_8)
                val started = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", "-")
                    .redirectErrorStream(true)
                    .apply {
                        environment()["PAPERCLIP_TEXT"] = file.absolutePath
                        environment()["PAPERCLIP_LANG"] = language(text)
                    }
                    .start()
                process = started
                started.outputStream.bufferedWriter().use { it.write(SCRIPT) }
                started.inputStream.readAllBytes()
                started.waitFor()
            } finally {
                file.delete()
                if (_speaking.value == itemId) _speaking.value = null
            }
        }
    }

    fun stop() {
        process?.let { p -> p.descendants().forEach { it.destroy() }; p.destroy() }
        process = null
        _speaking.value = null
    }

    private val ITALIAN = setOf("il", "lo", "la", "gli", "le", "di", "che", "e", "è", "non", "per", "un", "una", "con", "del", "della", "sono")
    private val ENGLISH = setOf("the", "and", "of", "to", "is", "in", "that", "it", "for", "with", "this", "are", "you", "on")

    /** "it" or "en" from the most common words; Italian when unsure, like the app. */
    fun language(text: String): String {
        val words = text.lowercase().split(Regex("[^\\p{L}]+")).take(2000)
        val it = words.count { it in ITALIAN }
        val en = words.count { it in ENGLISH }
        return if (en > it * 1.5) "en" else "it"
    }
}
