package com.project.paperclip.content

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.util.FileStorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Turns a recording into text with the device's speech recognizer, on the device when it has
 * the language. The text goes into the item's [ItemContent], so the search finds it and it
 * travels with backups and sync. Runs in the app's own scope: leaving the screen doesn't stop it.
 *
 * The recognizer takes the audio from a pipe (Android 13+): the file is decoded and resampled
 * to the 16 kHz mono PCM it expects while it reads.
 */
object AudioTranscriber {

    /** Items being transcribed, and the last error of each (until the next attempt). */
    data class Status(val running: Set<Long> = emptySet(), val errors: Map<Long, String> = emptyMap())

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun start(context: Context, item: ArchiveItem) {
        if (item.id in _status.value.running) return
        val appContext = context.applicationContext
        _status.update { Status(it.running + item.id, it.errors - item.id) }
        scope.launch {
            val error = try {
                transcribeItem(appContext, item)
            } catch (e: Exception) {
                Log.w("AudioTranscriber", "Transcription of item ${item.id} failed", e)
                "Trascrizione non riuscita"
            }
            _status.update { current ->
                Status(current.running - item.id, if (error != null) current.errors + (item.id to error) else current.errors)
            }
        }
    }

    /** Null when done, otherwise the message to show. */
    private suspend fun transcribeItem(context: Context, item: ArchiveItem): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "La trascrizione richiede Android 13 o successivo"
        val path = item.contentUrl ?: return "File audio mancante"
        val file = FileStorageManager.resolveMediaFile(context, path)?.takeIf { it.isFile } ?: return "File audio mancante"
        return when (val outcome = transcribe(context, file, Locale.getDefault())) {
            is Outcome.Text -> {
                PaperclipDatabase.getDatabase(context).itemContentDao().upsert(
                    ItemContent(
                        itemId = item.id,
                        sourceKey = path,
                        text = outcome.text.take(MAX_CHARS),
                        indexedAt = System.currentTimeMillis(),
                        attemptedAt = System.currentTimeMillis()
                    )
                )
                null
            }
            Outcome.NoSpeech -> "Nessuna parola riconosciuta nella registrazione"
            is Outcome.Error -> outcome.message
        }
    }

    private sealed interface Outcome {
        data class Text(val text: String) : Outcome
        data object NoSpeech : Outcome
        data class Error(val message: String) : Outcome
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun transcribe(context: Context, file: File, locale: Locale): Outcome {
        if (!SpeechRecognizer.isRecognitionAvailable(context) && !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            return Outcome.Error("Nessun servizio di riconoscimento vocale sul dispositivo")
        }
        val language = locale.toLanguageTag()
        val probe = recognizeIntent(language)
        // On the device if its model for the language is there; otherwise the default service (it may use the network)
        val onDevice = SpeechRecognizer.isOnDeviceRecognitionAvailable(context) && when (onDeviceSupport(context, probe, language)) {
            Support.INSTALLED -> true
            Support.DOWNLOADABLE -> return Outcome.Error(
                "Sto scaricando il modello di riconoscimento per questa lingua: riprova tra qualche minuto"
            )
            Support.NONE -> false
        }
        if (!onDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
            return Outcome.Error("Il riconoscimento vocale non supporta questa lingua sul dispositivo")
        }

        val pipe = ParcelFileDescriptor.createPipe()
        val readSide = pipe[0]
        val writeSide = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
        val decoding = CoroutineScope(Dispatchers.IO).launch {
            try {
                writeSide.use { decodeToPcm(file, it) }
            } catch (e: IOException) {
                // The recognizer stopped reading (error or done): nothing more to send
                Log.d("AudioTranscriber", "Decoding stopped: ${e.message}")
            }
        }
        val durationMs = audioDurationMs(file)
        val timeout = (durationMs * 3).coerceAtLeast(0) + 60_000
        val outcome = try {
            withTimeoutOrNull(timeout) { recognize(context, onDevice, recognizeIntent(language).withAudioSource(readSide)) }
                ?: Outcome.Error("La trascrizione ha impiegato troppo tempo")
        } finally {
            decoding.cancel()
            runCatching { readSide.close() }
            runCatching { writeSide.close() }
        }
        return outcome
    }

    private fun recognizeIntent(language: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun Intent.withAudioSource(source: ParcelFileDescriptor) = apply {
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE)
        // One session for the whole file, with results for each stretch of speech
        putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
    }

    private enum class Support { INSTALLED, DOWNLOADABLE, NONE }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun onDeviceSupport(context: Context, intent: Intent, language: String): Support =
        withContext(Dispatchers.Main) {
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            try {
                val support = withTimeoutOrNull(10_000) {
                    suspendCancellableCoroutine<RecognitionSupport?> { continuation ->
                        recognizer.checkRecognitionSupport(intent, ContextCompat.getMainExecutor(context), object : RecognitionSupportCallback {
                            override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                                if (continuation.isActive) continuation.resume(recognitionSupport)
                            }

                            override fun onError(error: Int) {
                                if (continuation.isActive) continuation.resume(null)
                            }
                        })
                    }
                } ?: return@withContext Support.NONE
                fun List<String>.has() = any { it.equals(language, true) || it.substringBefore('-').equals(language.substringBefore('-'), true) }
                when {
                    support.installedOnDeviceLanguages.has() -> Support.INSTALLED
                    support.pendingOnDeviceLanguages.has() -> Support.DOWNLOADABLE
                    support.supportedOnDeviceLanguages.has() -> {
                        recognizer.triggerModelDownload(intent)
                        Support.DOWNLOADABLE
                    }
                    else -> Support.NONE
                }
            } finally {
                recognizer.destroy()
            }
        }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun recognize(context: Context, onDevice: Boolean, intent: Intent): Outcome = withContext(Dispatchers.Main) {
        val recognizer = if (onDevice) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        try {
            suspendCancellableCoroutine { continuation ->
                val text = StringBuilder()
                fun finish(outcome: Outcome) {
                    if (continuation.isActive) continuation.resume(outcome)
                }
                fun collect(results: Bundle?) {
                    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        ?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { text.append(if (text.isEmpty()) "" else " ").append(sentence(it)) }
                }
                fun done() = finish(if (text.isBlank()) Outcome.NoSpeech else Outcome.Text(text.toString()))
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onSegmentResults(segmentResults: Bundle) = collect(segmentResults)
                    override fun onEndOfSegmentedSession() = done()
                    // Services without segmented sessions answer once, for the whole audio
                    override fun onResults(results: Bundle?) {
                        collect(results)
                        done()
                    }
                    override fun onError(error: Int) {
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> done()
                            else -> finish(if (text.isNotBlank()) Outcome.Text(text.toString()) else Outcome.Error(errorMessage(error)))
                        }
                    }
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
                recognizer.startListening(intent)
                continuation.invokeOnCancellation { recognizer.cancel() }
            }
        } finally {
            recognizer.destroy()
        }
    }

    /** A recognized stretch as a sentence: capital letter, final full stop. */
    private fun sentence(text: String): String {
        val capitalized = text.replaceFirstChar { it.titlecase(Locale.getDefault()) }
        return if (capitalized.last() in ".!?…") capitalized else "$capitalized."
    }

    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "Il riconoscimento vocale non supporta questa lingua sul dispositivo"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER,
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Serve una connessione per trascrivere in questa lingua"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Consenti a Paperclip l'uso del microfono per trascrivere"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS ->
            "Il riconoscimento vocale è occupato: riprova tra poco"
        SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT, SpeechRecognizer.ERROR_CLIENT ->
            "Il riconoscimento vocale del dispositivo non accetta file audio"
        else -> "Trascrizione non riuscita (errore $error)"
    }

    private fun audioDurationMs(file: File): Long = runCatching {
        MediaExtractor().run {
            try {
                setDataSource(file.absolutePath)
                (0 until trackCount).map { getTrackFormat(it) }
                    .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                    ?.takeIf { it.containsKey(MediaFormat.KEY_DURATION) }
                    ?.getLong(MediaFormat.KEY_DURATION)?.div(1000)
            } finally {
                release()
            }
        }
    }.getOrNull() ?: 0L

    /** Decodes the first audio track of [file] into 16-bit mono PCM at [SAMPLE_RATE] Hz, written to [out]. */
    private fun decodeToPcm(file: File, out: OutputStream) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("Nessuna traccia audio")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var resampler = Resampler(format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val bytes = ByteArray(16 * 1024)
            var filled = 0
            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = decoder.outputFormat
                        channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        resampler = Resampler(outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                    }
                    outIndex >= 0 -> {
                        val buffer = decoder.getOutputBuffer(outIndex)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val samples = buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val frames = samples.remaining() / channels
                        val mono = ShortArray(frames)
                        for (frame in 0 until frames) {
                            var sum = 0
                            for (channel in 0 until channels) sum += samples.get(frame * channels + channel)
                            mono[frame] = (sum / channels).toShort()
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        resampler.process(mono) { sample ->
                            bytes[filled++] = (sample.toInt() and 0xFF).toByte()
                            bytes[filled++] = (sample.toInt() shr 8 and 0xFF).toByte()
                            if (filled == bytes.size) {
                                out.write(bytes, 0, filled)
                                filled = 0
                            }
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            if (filled > 0) out.write(bytes, 0, filled)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /** Linear resampling of a mono stream to [SAMPLE_RATE], fed one buffer at a time. */
    private class Resampler(inputRate: Int) {
        private val step = inputRate.toDouble() / SAMPLE_RATE
        /** Position of the next output sample, in input samples from the start of the stream. */
        private var time = 0.0
        /** Index in the stream of the first sample of the next buffer. */
        private var base = 0L
        private var previous: Short = 0

        fun process(input: ShortArray, emit: (Short) -> Unit) {
            if (input.isEmpty()) return
            val last = base + input.size - 1
            fun sample(index: Long): Int = if (index < base) previous.toInt() else input[(index - base).toInt()].toInt()
            // Up to the last sample: past it, the interpolation would need the next buffer
            while (time <= last) {
                val index = Math.floor(time).toLong()
                val fraction = time - index
                val value = if (fraction == 0.0 || index == last) {
                    sample(index)
                } else {
                    (sample(index) * (1 - fraction) + sample(index + 1) * fraction).toInt()
                }
                emit(value.toShort())
                time += step
            }
            previous = input.last()
            base += input.size
        }
    }

    private const val SAMPLE_RATE = 16_000
    private const val MAX_CHARS = 100_000
}
