package com.project.paperclip.util

import android.content.Context
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

class AudioRecorderManager(
    private val context: Context,
    private val fileStorageManager: FileStorageManager
) {
    private var mediaRecorder: MediaRecorder? = null
    private var currentOutputFile: File? = null
    private var autoStoppedPath: String? = null
    private var startTimeMs: Long = 0L
    private var pausedDurationMs: Long = 0L
    private var pauseStartTimeMs: Long = 0L
    private val handler = Handler(Looper.getMainLooper())

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs

    private val _amplitudeLevel = MutableStateFlow(0f)
    val amplitudeLevel: StateFlow<Float> = _amplitudeLevel

    private val updateRunnable = object : Runnable {
        override fun run() {
            if (_isRecording.value && !_isPaused.value) {
                val elapsed = (System.currentTimeMillis() - startTimeMs) - pausedDurationMs
                if (elapsed >= MAX_RECORDING_DURATION_MS) {
                    _durationMs.value = MAX_RECORDING_DURATION_MS
                    _amplitudeLevel.value = 0f
                    autoStoppedPath = stopRecording()
                } else {
                    _durationMs.value = elapsed
                    val rawAmp = try {
                        mediaRecorder?.maxAmplitude ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    _amplitudeLevel.value = (rawAmp / 28000f).coerceIn(0f, 1f)
                    handler.postDelayed(this, 100)
                }
            }
        }
    }

    fun startRecording(): Boolean {
        if (_isRecording.value) return false
        pausedDurationMs = 0L

        // Try configurations from highest quality down; the first one the device accepts wins.
        for (config in recordingConfigs()) {
            val outputFile = fileStorageManager.createAudioOutputFile(config.extension)
            currentOutputFile = outputFile
            if (setupRecorder(outputFile, config)) return true
            outputFile.delete()
        }
        currentOutputFile = null
        return false
    }

    private data class RecordingConfig(
        val audioSource: Int,
        val outputFormat: Int,
        val audioEncoder: Int,
        val extension: String,
        val sampleRate: Int? = null,
        val bitRate: Int? = null,
        val channels: Int? = null
    )

    private fun recordingConfigs(): List<RecordingConfig> {
        // UNPROCESSED skips the voice-call processing (noise suppression, AGC) that degrades
        // fidelity; only use it where the device declares support for it.
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val supportsUnprocessed =
            audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val bestSource =
            if (supportsUnprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.MIC

        fun aac(source: Int, sampleRate: Int, bitRate: Int, channels: Int) = RecordingConfig(
            audioSource = source,
            outputFormat = MediaRecorder.OutputFormat.MPEG_4,
            audioEncoder = MediaRecorder.AudioEncoder.AAC,
            extension = "m4a",
            sampleRate = sampleRate,
            bitRate = bitRate,
            channels = channels
        )

        return listOf(
            aac(bestSource, 48_000, 256_000, 2),
            aac(MediaRecorder.AudioSource.MIC, 48_000, 192_000, 1),
            aac(MediaRecorder.AudioSource.MIC, 44_100, 128_000, 1),
            // Last resort: narrowband AMR, supported by all Android hardware
            RecordingConfig(
                audioSource = MediaRecorder.AudioSource.MIC,
                outputFormat = MediaRecorder.OutputFormat.THREE_GPP,
                audioEncoder = MediaRecorder.AudioEncoder.AMR_NB,
                extension = "3gp"
            )
        )
    }

    private fun setupRecorder(outputFile: File, config: RecordingConfig): Boolean {
        try {
            if (outputFile.exists()) outputFile.delete()
            outputFile.parentFile?.mkdirs()
        } catch (_: Exception) {}

        try {
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder = recorder
            recorder.setAudioSource(config.audioSource)
            recorder.setOutputFormat(config.outputFormat)
            recorder.setAudioEncoder(config.audioEncoder)
            config.sampleRate?.let { recorder.setAudioSamplingRate(it) }
            config.bitRate?.let { recorder.setAudioEncodingBitRate(it) }
            config.channels?.let { recorder.setAudioChannels(it) }
            recorder.setOutputFile(outputFile.absolutePath)
            recorder.setMaxDuration(MAX_RECORDING_DURATION_MS.toInt())

            recorder.prepare()
            recorder.start()

            startTimeMs = System.currentTimeMillis()
            _isRecording.value = true
            _isPaused.value = false
            _durationMs.value = 0L
            _amplitudeLevel.value = 0f

            handler.post(updateRunnable)
            return true
        } catch (e: Exception) {
            e.printStackTrace()
            cleanup()
            return false
        }
    }

    fun pauseRecording() {
        if (!_isRecording.value || _isPaused.value) return
        try {
            mediaRecorder?.pause()
            _isPaused.value = true
            pauseStartTimeMs = System.currentTimeMillis()
            _amplitudeLevel.value = 0f
            handler.removeCallbacks(updateRunnable)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun resumeRecording() {
        if (!_isRecording.value || !_isPaused.value) return
        try {
            mediaRecorder?.resume()
            _isPaused.value = false
            pausedDurationMs += (System.currentTimeMillis() - pauseStartTimeMs)
            handler.post(updateRunnable)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopRecording(): String? {
        if (!_isRecording.value) {
            // Already stopped by the max-duration limit: hand over that recording.
            return autoStoppedPath.also { autoStoppedPath = null }
        }
        val outputFile = currentOutputFile

        try {
            mediaRecorder?.stop()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try {
                mediaRecorder?.release()
            } catch (_: Exception) {}
            mediaRecorder = null
            handler.removeCallbacks(updateRunnable)
            _isRecording.value = false
            _isPaused.value = false
            _amplitudeLevel.value = 0f
        }

        // The file is now complete and owned by the caller: forget it, otherwise a later
        // cancelRecording() (e.g. from AddEditViewModel.resetState() after saving) deletes it.
        currentOutputFile = null

        return if (outputFile != null && outputFile.exists() && outputFile.length() > 0) {
            outputFile.absolutePath
        } else {
            null
        }
    }

    fun cancelRecording() {
        handler.removeCallbacks(updateRunnable)
        try {
            mediaRecorder?.stop()
        } catch (_: Exception) {
            // Ignore
        } finally {
            mediaRecorder?.release()
            mediaRecorder = null
            _isRecording.value = false
            _isPaused.value = false
            currentOutputFile?.delete()
            currentOutputFile = null
            autoStoppedPath?.let { File(it).delete() }
            autoStoppedPath = null
            _durationMs.value = 0L
            _amplitudeLevel.value = 0f
        }
    }

    private fun cleanup() {
        handler.removeCallbacks(updateRunnable)
        try {
            mediaRecorder?.release()
        } catch (_: Exception) {}
        mediaRecorder = null
        _isRecording.value = false
        _isPaused.value = false
        _durationMs.value = 0L
        _amplitudeLevel.value = 0f
    }

    companion object {
        const val MAX_RECORDING_DURATION_MS = 60_000L // 1 Minute Max
    }
}
