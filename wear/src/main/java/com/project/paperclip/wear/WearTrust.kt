package com.project.paperclip.wear

import android.app.KeyguardManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Whether the watch can vouch for who is using it, so the phone shares a PIN-locked archive: the
 * watch has a screen lock, is unlocked right now, and is on a wrist. Sent with every request
 * (`PhoneClient`); the phone also requires the watch to be connected nearby.
 */
object WearTrust {

    /** Checked on every request, which come in bursts: one sensor reading serves a few seconds. */
    private const val CACHE_MS = 5_000L
    private const val SENSOR_TIMEOUT_MS = 1_000L

    @Volatile private var cached: Pair<Long, Boolean>? = null

    suspend fun isTrusted(context: Context): Boolean {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        // Without a screen lock "unlocked" proves nothing; locked, the wearer hasn't unlocked it
        if (!keyguard.isDeviceSecure || keyguard.isDeviceLocked) return false
        cached?.let { (at, onWrist) -> if (System.currentTimeMillis() - at < CACHE_MS) return onWrist }
        // No sensor or no reading: rely on the lock, which Wear OS engages when the watch comes off
        val onWrist = isOnWrist(context) ?: true
        cached = System.currentTimeMillis() to onWrist
        return onWrist
    }

    /** The off-body sensor's reading (on-change: it reports the current state when registered). */
    private suspend fun isOnWrist(context: Context): Boolean? {
        val sensorManager = context.getSystemService(SensorManager::class.java)
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT, true) ?: return null
        return withTimeoutOrNull(SENSOR_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        sensorManager.unregisterListener(this)
                        // 1.0 = on body, 0.0 = off body
                        if (cont.isActive) cont.resume(event.values[0] > 0.5f)
                    }
                    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
                }
                sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
                cont.invokeOnCancellation { sensorManager.unregisterListener(listener) }
            }
        }
    }
}
