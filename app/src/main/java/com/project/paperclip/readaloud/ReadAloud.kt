package com.project.paperclip.readaloud

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Reads an article or a note aloud with the device's text-to-speech engine, one [ReadAloudText.Segment]
 * at a time, so it can pause, skip and show where it is. One reading at a time for the whole app;
 * [ReadAloudService] keeps it going with the screen off and shows its controls in a notification.
 */
object ReadAloud {

    data class State(
        val itemId: Long,
        val title: String,
        val segments: List<ReadAloudText.Segment>,
        val index: Int,
        val playing: Boolean,
        val speed: Float
    ) {
        val current: ReadAloudText.Segment? get() = segments.getOrNull(index)
        /** Reader block of the segment being read; -1: none. */
        val block: Int get() = current?.block ?: -1
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    private lateinit var appContext: Context
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var language: Locale? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var focusRequest: AudioFocusRequest? = null

    /** Starts reading [segments] of item [itemId] from [fromIndex], replacing any other reading. */
    fun start(context: Context, itemId: Long, title: String, segments: List<ReadAloudText.Segment>, fromIndex: Int = 0) {
        if (segments.isEmpty()) {
            Toast.makeText(context, "Niente da leggere", Toast.LENGTH_SHORT).show()
            return
        }
        appContext = context.applicationContext
        language = ReadAloudText.guessLanguage(segments.take(30).joinToString(" ") { it.text })
        _state.value = State(itemId, title, segments, fromIndex.coerceIn(segments.indices), playing = true, speed = savedSpeed(context))
        // From the background (the watch asked for it) Android may refuse the service: the reading
        // still starts, only without its notification
        try {
            ContextCompat.startForegroundService(appContext, ReadAloudService.intent(appContext))
        } catch (_: RuntimeException) {
        }
        val engine = tts
        if (engine == null) {
            ttsReady = false
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    tts?.setOnUtteranceProgressListener(progressListener)
                    tts?.setAudioAttributes(ATTRIBUTES)
                    speakCurrent()
                } else {
                    Toast.makeText(appContext, "Sintesi vocale non disponibile su questo dispositivo", Toast.LENGTH_LONG).show()
                    stop()
                }
            }
        } else if (ttsReady) {
            speakCurrent()
        }
    }

    fun pause() {
        _state.update { it?.copy(playing = false) }
        tts?.stop()
        abandonFocus()
    }

    fun resume() {
        if (_state.value == null) return
        _state.update { it?.copy(playing = true) }
        speakCurrent()
    }

    fun toggle() = if (_state.value?.playing == true) pause() else resume()

    fun next() {
        jumpTo((_state.value ?: return).index + 1)
    }

    fun previous() {
        jumpTo((_state.value ?: return).index - 1)
    }

    /** Goes to segment [index] and keeps playing or paused as it was. */
    fun jumpTo(index: Int) {
        val current = _state.value ?: return
        _state.value = current.copy(index = index.coerceIn(current.segments.indices))
        if (current.playing) speakCurrent()
    }

    fun setSpeed(context: Context, speed: Float) {
        prefs(context).edit { putFloat(KEY_SPEED, speed) }
        val current = _state.value ?: return
        _state.value = current.copy(speed = speed)
        if (current.playing) speakCurrent()
    }

    fun stop() {
        _state.value = null
        tts?.stop()
        abandonFocus()
    }

    /** Releases the engine; called when the service ends. */
    internal fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
    }

    private fun speakCurrent() {
        val engine = tts ?: return
        val state = _state.value ?: return
        if (!ttsReady || !state.playing) return
        val segment = state.current ?: return stop()
        if (!requestFocus()) {
            pause()
            return
        }
        language?.let { if (engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE) engine.language = it }
        engine.setSpeechRate(state.speed)
        engine.speak(segment.text, TextToSpeech.QUEUE_FLUSH, null, utteranceId(state.itemId, state.index))
    }

    private fun utteranceId(itemId: Long, index: Int) = "$itemId:$index"

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            mainHandler.post {
                val state = _state.value ?: return@post
                // A segment interrupted by a pause or a jump also ends here: only the current one moves on
                if (!state.playing || utteranceId != utteranceId(state.itemId, state.index)) return@post
                if (state.index + 1 < state.segments.size) {
                    _state.value = state.copy(index = state.index + 1)
                    speakCurrent()
                } else {
                    stop()
                }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            mainHandler.post { onDone(utteranceId) }
        }
    }

    private fun requestFocus(): Boolean {
        val manager = appContext.getSystemService(AudioManager::class.java)
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(ATTRIBUTES)
            .setOnAudioFocusChangeListener { change ->
                // A call or another app's audio: pause, the user resumes when they want
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    mainHandler.post { pause() }
                }
            }
            .build()
            .also { focusRequest = it }
        return manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        val request = focusRequest ?: return
        if (::appContext.isInitialized) appContext.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(request)
    }

    private fun savedSpeed(context: Context) = prefs(context).getFloat(KEY_SPEED, 1f)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("read_aloud", Context.MODE_PRIVATE)

    /** Speeds offered by the player, in order. */
    val SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f)

    private const val KEY_SPEED = "speed"

    private val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
}
