package com.project.paperclip.desktop.media

import com.project.paperclip.desktop.FileImport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Photos and videos from the PC's camera (phone: the in-app CameraX screens). Java can't reach a
 * webcam, so Windows' own Camera app takes them: Paperclip opens it and, for a while, adds every
 * photo or video it saves in the Camera Roll as an item, like the phone's capture does.
 */
class WindowsCamera(private val scope: CoroutineScope, private val onCaptured: suspend (List<File>) -> Unit) {

    private var watcher: Job? = null
    private val _watching = MutableStateFlow(false)
    /** True while Paperclip waits for the Camera app's photos. */
    val watching: StateFlow<Boolean> = _watching.asStateFlow()

    /** The Camera Roll, where the Camera app saves (it may be redirected, e.g. to OneDrive). */
    val cameraRoll: File? by lazy {
        runCatching {
            val process = ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                "(New-Object -ComObject Shell.Application).NameSpace('shell:Camera Roll').Self.Path"
            ).redirectErrorStream(true).start()
            val path = process.inputStream.bufferedReader().readText().trim()
            process.waitFor(15, TimeUnit.SECONDS)
            File(path).takeIf { it.isDirectory }
        }.getOrNull() ?: File(System.getProperty("user.home"), "Pictures/Camera Roll").takeIf { it.isDirectory }
    }

    /** Opens the Camera app and watches the Camera Roll for [WATCH_MS]. */
    fun open(): Boolean {
        val roll = cameraRoll ?: return false
        if (runCatching { ProcessBuilder("explorer.exe", "microsoft.windows.camera:").start() }.isFailure) return false
        watcher?.cancel()
        val since = System.currentTimeMillis() - 2_000
        val known = roll.listFiles().orEmpty().map { it.name }.toMutableSet()
        _watching.value = true
        watcher = scope.launch(Dispatchers.IO) {
            val end = System.currentTimeMillis() + WATCH_MS
            try {
                while (isActive && System.currentTimeMillis() < end) {
                    delay(POLL_MS)
                    // Finished files only: the size has stopped changing between two looks
                    val fresh = roll.listFiles().orEmpty().filter {
                        it.isFile && it.name !in known && it.lastModified() >= since && FileImport.typeOf(it) != null
                    }
                    val ready = fresh.filter { file ->
                        val size = file.length()
                        delay(800)
                        size > 0 && file.length() == size
                    }
                    if (ready.isNotEmpty()) {
                        known += ready.map { it.name }
                        onCaptured(ready)
                    }
                }
            } finally {
                _watching.value = false
            }
        }
        return true
    }

    fun stop() {
        watcher?.cancel()
        _watching.value = false
    }

    companion object {
        private const val WATCH_MS = 15 * 60 * 1000L
        private const val POLL_MS = 1500L
    }
}
