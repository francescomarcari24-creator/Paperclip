package com.project.paperclip.sharing

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement

/**
 * The user's own devices, allowed to sync the whole archive with this one (P2PSyncManager).
 * Two devices are paired once: they agree on a key over the Wi-Fi (ECDH) and each screen shows
 * a code derived from both public keys; the user confirms it is the same on the two phones, so
 * nobody else on the network can have stepped in. Every sync request is then signed with the
 * key ([SharedFolders.sign]).
 *
 * Kept on the device only, excluded from the system backup (data_extraction_rules.xml).
 */
class TrustedDevices private constructor(context: Context) {

    data class Device(val deviceId: String, val name: String, val secret: String, val pairedAt: Long)

    private val prefs = context.applicationContext.getSharedPreferences("trusted_devices", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<Device>>() {}.type

    private val _devices = MutableStateFlow(load())
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()

    private fun load(): List<Device> =
        runCatching { gson.fromJson<List<Device>>(prefs.getString(KEY, null) ?: return emptyList(), listType) }.getOrNull().orEmpty()

    fun byId(deviceId: String?): Device? = _devices.value.firstOrNull { it.deviceId == deviceId }

    @Synchronized
    fun add(device: Device) = save(_devices.value.filterNot { it.deviceId == device.deviceId } + device)

    @Synchronized
    fun remove(deviceId: String) = save(_devices.value.filterNot { it.deviceId == deviceId })

    private fun save(list: List<Device>) {
        prefs.edit { putString(KEY, gson.toJson(list)) }
        _devices.value = list
    }

    /** One side of a pairing: its key pair, until the shared key is derived. */
    class Pairing {
        private val keyPair: KeyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()

        /** Public key to send to the other device (X.509, Base64). */
        val publicKey: String = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        /**
         * The key shared with the device whose public key is [peerPublicKey], and the code to
         * compare. [requesterKey] and [responderKey]: the two public keys in the order of the
         * exchange, the same on both sides.
         */
        fun derive(peerPublicKey: String, requesterKey: String, responderKey: String): Result {
            val peer = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(peerPublicKey)))
            val shared = KeyAgreement.getInstance("ECDH").run {
                init(keyPair.private)
                doPhase(peer, true)
                generateSecret()
            }
            val transcript = (requesterKey + "|" + responderKey).toByteArray(Charsets.UTF_8)
            val secret = MessageDigest.getInstance("SHA-256").run {
                update("paperclip-pair-key".toByteArray(Charsets.UTF_8))
                update(shared)
                digest(transcript)
            }
            shared.fill(0)
            // The code covers both public keys: someone in the middle would show different codes
            val codeHash = MessageDigest.getInstance("SHA-256").digest(transcript)
            val code = (ByteBuffer.wrap(codeHash).int.toLong() and 0xFFFFFFFFL) % 1_000_000
            return Result(secret.joinToString("") { "%02x".format(it) }, "%06d".format(code))
        }

        data class Result(val secret: String, val code: String)
    }

    companion object {
        private const val KEY = "devices"

        @Volatile private var instance: TrustedDevices? = null

        fun get(context: Context): TrustedDevices =
            instance ?: synchronized(this) { instance ?: TrustedDevices(context).also { instance = it } }
    }
}
