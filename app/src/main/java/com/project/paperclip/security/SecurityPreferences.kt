package com.project.paperclip.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "security_settings")

class SecurityPreferences(private val context: Context) {

    companion object {
        val KEY_LOCK_ENABLED = booleanPreferencesKey("is_lock_enabled")
        val KEY_PIN_HASH = stringPreferencesKey("pin_hash")
        val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("is_biometric_enabled")
        val KEY_LOCK_TIMEOUT_SECONDS = longPreferencesKey("lock_timeout_seconds")
    }

    val isLockEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_LOCK_ENABLED] ?: false
    }

    val pinHashFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[KEY_PIN_HASH]
    }

    val isBiometricEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_BIOMETRIC_ENABLED] ?: true
    }

    val lockTimeoutSecondsFlow: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[KEY_LOCK_TIMEOUT_SECONDS] ?: 0L
    }

    suspend fun setPin(pin: String) {
        val hash = hashPin(pin)
        context.dataStore.edit { prefs ->
            prefs[KEY_LOCK_ENABLED] = true
            prefs[KEY_PIN_HASH] = hash
        }
    }

    suspend fun setLockEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BIOMETRIC_ENABLED] = enabled
        }
    }

    suspend fun setLockTimeoutSeconds(seconds: Long) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LOCK_TIMEOUT_SECONDS] = seconds
        }
    }

    suspend fun clearSecurity() {
        context.dataStore.edit { prefs ->
            prefs[KEY_LOCK_ENABLED] = false
            prefs.remove(KEY_PIN_HASH)
        }
    }

    fun hashPin(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(pin.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
