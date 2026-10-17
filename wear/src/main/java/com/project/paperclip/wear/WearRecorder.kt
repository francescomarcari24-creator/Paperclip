package com.project.paperclip.wear

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records the watch microphone to an AAC file (.m4a), the format the phone's recorder uses. */
class WearRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    /** Starts a new recording; false if the microphone couldn't be opened. */
    fun start(): Boolean {
        cancel()
        val output = File(context.cacheDir, "recording_${System.currentTimeMillis()}.m4a")
        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION") MediaRecorder()
        }
        return try {
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                // Voice notes: mono at a modest bitrate keeps the transfer to the phone short
                setAudioChannels(1)
                setAudioSamplingRate(44_100)
                setAudioEncodingBitRate(64_000)
                setOutputFile(output.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            file = output
            startedAt = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            mediaRecorder.release()
            output.delete()
            false
        }
    }

    val elapsedMs: Long get() = if (recorder != null) System.currentTimeMillis() - startedAt else 0L

    /** Stops and returns the recorded file, or null if nothing usable was recorded. */
    fun stop(): File? {
        val mediaRecorder = recorder ?: return null
        val output = file
        recorder = null
        file = null
        return try {
            mediaRecorder.stop()
            output
        } catch (e: Exception) {
            // stop() fails when stopped right after start: no audio was written
            output?.delete()
            null
        } finally {
            mediaRecorder.release()
        }
    }

    fun cancel() {
        stop()?.delete()
    }
}
