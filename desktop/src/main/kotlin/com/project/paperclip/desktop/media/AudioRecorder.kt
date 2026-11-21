package com.project.paperclip.desktop.media

import com.project.paperclip.desktop.DesktopStorage
import com.project.paperclip.desktop.backup.BackupArchive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Recordings made on the PC (phone: `AudioRecorderManager`): the default microphone, mono 16-bit
 * at [SAMPLE_RATE]. The phone records AAC (.m4a); Java has no AAC encoder, so the PC writes WAV,
 * which the phone plays and transcribes as well. The file goes straight into the media folder.
 */
class AudioRecorder {
    data class Recording(val path: String, val durationMs: Long)

    private val format = AudioFormat(SAMPLE_RATE, 16, 1, true, false)
    private var line: TargetDataLine? = null
    private var file: File? = null
    private var worker: Thread? = null
    @Volatile private var startedAt = 0L

    /** 0..1, the loudness of the last chunk, for the level meter. */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    val isRecording: Boolean get() = line != null

    /** Starts recording; throws when no microphone can be opened (none, or blocked by Windows' privacy settings). */
    fun start() {
        check(line == null) { "Già in registrazione" }
        val info = DataLine.Info(TargetDataLine::class.java, format)
        if (!AudioSystem.isLineSupported(info)) error("Nessun microfono disponibile")
        val mic = AudioSystem.getLine(info) as TargetDataLine
        mic.open(format)
        val target = File(DesktopStorage.mediaDir, "audio_${System.currentTimeMillis()}.wav")
        file = target
        line = mic
        startedAt = System.currentTimeMillis()
        mic.start()
        worker = thread(name = "paperclip-recorder", isDaemon = true) {
            // Raw PCM first, the WAV header is written once the length is known
            val pcm = File(target.parentFile, target.name + ".pcm")
            pcm.outputStream().buffered().use { out ->
                val buffer = ByteArray(4096)
                while (line === mic) {
                    val read = mic.read(buffer, 0, buffer.size)
                    if (read <= 0) continue
                    out.write(buffer, 0, read)
                    var peak = 0
                    var i = 0
                    while (i + 1 < read) {
                        val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
                        peak = maxOf(peak, abs(sample.toShort().toInt()))
                        i += 2
                    }
                    _level.value = peak / 32768f
                    _elapsedMs.value = System.currentTimeMillis() - startedAt
                }
            }
        }
    }

    /** Stops and writes the WAV; returns its stored path and length. */
    fun stop(): Recording? {
        val mic = line ?: return null
        line = null
        mic.stop()
        mic.close()
        worker?.join(5000)
        worker = null
        val target = file ?: return null
        val pcm = File(target.parentFile, target.name + ".pcm")
        val frames = pcm.length() / format.frameSize
        AudioInputStream(pcm.inputStream().buffered(), format, frames).use { stream ->
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, target)
        }
        pcm.delete()
        _level.value = 0f
        val duration = (frames * 1000 / SAMPLE_RATE).toLong()
        return Recording(BackupArchive.localMediaPath(DesktopStorage.mediaDir, target.name), duration)
    }

    /** Stops without keeping anything. */
    fun discard() {
        val target = file
        stop()
        target?.delete()
    }

    companion object {
        const val SAMPLE_RATE = 22_050f
    }
}
