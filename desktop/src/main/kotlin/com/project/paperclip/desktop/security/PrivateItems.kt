package com.project.paperclip.desktop.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Private items on the PC (phone: `security/PrivateItems`): hidden until the user proves who they
 * are with Windows Hello (face, fingerprint or PIN of the Windows account), like the phone's
 * screen lock. The reveal ends when the window goes to the notification area or is minimized.
 */
object PrivateItems {
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    /** Asks Windows Hello; true when the user was verified. */
    suspend fun unlock(): WindowsHello.Result {
        if (_unlocked.value) return WindowsHello.Result.VERIFIED
        val result = WindowsHello.verify("Paperclip: mostra gli elementi privati")
        if (result == WindowsHello.Result.VERIFIED) _unlocked.value = true
        return result
    }

    fun lock() {
        _unlocked.value = false
    }
}

/**
 * Windows Hello through WinRT's `UserConsentVerifier`, the system prompt other apps use. The JVM
 * can't call WinRT, Windows PowerShell can: the check runs there, and its answer comes back.
 */
object WindowsHello {
    enum class Result { VERIFIED, CANCELED, NOT_AVAILABLE, FAILED }

    private val SCRIPT = """
        ${'$'}ErrorActionPreference = 'Stop'
        Add-Type -AssemblyName System.Runtime.WindowsRuntime
        ${'$'}null = [Windows.Security.Credentials.UI.UserConsentVerifier,Windows.Security.Credentials.UI,ContentType=WindowsRuntime]
        ${'$'}asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { ${'$'}_.Name -eq 'AsTask' -and ${'$'}_.GetParameters().Count -eq 1 -and ${'$'}_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
        function Await(${'$'}op, ${'$'}type) { ${'$'}t = ${'$'}asTask.MakeGenericMethod(${'$'}type).Invoke(${'$'}null, @(${'$'}op)); ${'$'}t.Wait(-1) | Out-Null; ${'$'}t.Result }
        ${'$'}available = Await ([Windows.Security.Credentials.UI.UserConsentVerifier]::CheckAvailabilityAsync()) ([Windows.Security.Credentials.UI.UserConsentVerifierAvailability])
        if ("${'$'}available" -ne 'Available') { 'NOT_AVAILABLE'; exit }
        ${'$'}result = Await ([Windows.Security.Credentials.UI.UserConsentVerifier]::RequestVerificationAsync(${'$'}env:PAPERCLIP_HELLO_MESSAGE)) ([Windows.Security.Credentials.UI.UserConsentVerificationResult])
        "${'$'}result"
    """.trimIndent()

    suspend fun verify(message: String): Result = withContext(Dispatchers.IO) {
        runCatching {
            val process = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", "-")
                .redirectErrorStream(true)
                .apply { environment()["PAPERCLIP_HELLO_MESSAGE"] = message }
                .start()
            process.outputStream.bufferedWriter().use { it.write(SCRIPT) }
            val output = process.inputStream.bufferedReader().readText().trim().lines().lastOrNull().orEmpty()
            if (!process.waitFor(3, TimeUnit.MINUTES)) {
                process.destroy()
                return@runCatching Result.FAILED
            }
            when (output) {
                "Verified" -> Result.VERIFIED
                "Canceled" -> Result.CANCELED
                "NOT_AVAILABLE", "DeviceNotPresent", "NotConfiguredForUser", "DisabledByPolicy" -> Result.NOT_AVAILABLE
                else -> Result.FAILED
            }
        }.getOrDefault(Result.FAILED)
    }
}
