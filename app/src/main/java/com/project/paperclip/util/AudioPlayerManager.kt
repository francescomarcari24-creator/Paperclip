package com.project.paperclip.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class AudioPlayerManager(private val context: Context) {

    private var mediaPlayer: MediaPlayer? = null
    private var currentPlayingPath: String? = null
    private val handler = Handler(Looper.getMainLooper())

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    private val _currentPath = MutableStateFlow<String?>(null)
    val currentPath: StateFlow<String?> = _currentPath

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs

    private val _totalDurationMs = MutableStateFlow(0L)
    val totalDurationMs: StateFlow<Long> = _totalDurationMs

    private val updateProgressRunnable = object : Runnable {
        override fun run() {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    _currentPositionMs.value = player.currentPosition.toLong()
                    handler.postDelayed(this, 100)
                }
            }
        }
    }

    fun playAudio(filePath: String) {
        if (currentPlayingPath == filePath && mediaPlayer != null) {
            val player = mediaPlayer!!
            if (player.isPlaying) {
                player.pause()
                _isPlaying.value = false
                handler.removeCallbacks(updateProgressRunnable)
            } else {
                player.start()
                _isPlaying.value = true
                handler.post(updateProgressRunnable)
            }
            return
        }

        stopAudio()

        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
            }

            val prepared = when {
                filePath.startsWith("content://") ->
                    context.contentResolver.openFileDescriptor(filePath.toUri(), "r")?.use { pfd ->
                        player.setDataSource(pfd.fileDescriptor)
                        true
                    } ?: false
                filePath.startsWith("http://") || filePath.startsWith("https://") -> {
                    player.setDataSource(filePath)
                    true
                }
                else -> FileStorageManager.resolveMediaFile(context, filePath)?.let {
                    player.setDataSource(it.absolutePath)
                    true
                } ?: false
            }

            if (!prepared) {
                Toast.makeText(context, "File non trovato: $filePath", Toast.LENGTH_SHORT).show()
                player.release()
                return
            }
            player.prepare()

            player.setOnCompletionListener {
                _isPlaying.value = false
                _currentPositionMs.value = 0L
                handler.removeCallbacks(updateProgressRunnable)
            }

            mediaPlayer = player
            currentPlayingPath = filePath
            _currentPath.value = filePath
            _totalDurationMs.value = player.duration.toLong()
            _currentPositionMs.value = 0L

            player.start()
            _isPlaying.value = true
            handler.post(updateProgressRunnable)
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "Errore riproduzione: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            stopAudio()
        }
    }

    fun stopAudio() {
        handler.removeCallbacks(updateProgressRunnable)
        mediaPlayer?.let { player ->
            if (player.isPlaying) {
                player.stop()
            }
            player.release()
        }
        mediaPlayer = null
        currentPlayingPath = null
        _currentPath.value = null
        _isPlaying.value = false
        _currentPositionMs.value = 0L
        _totalDurationMs.value = 0L
    }
}
