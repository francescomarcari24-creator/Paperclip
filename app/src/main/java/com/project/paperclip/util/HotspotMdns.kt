package com.project.paperclip.util

import android.util.Log
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener

/**
 * mDNS on this phone's own hotspot, which Android's NSD leaves out: with the phone as the hotspot
 * (Android 17), NsdManager sends no query and advertises nothing on the hotspot interface
 * (`dumpsys servicediscovery`: sentQueries 0, no socket on swlan0), so the devices connected to it
 * (a PC, a tablet) never see this phone over Wi-Fi, nor it them. While P2P runs and the hotspot is
 * on, P2PSyncManager also runs this: jmDNS bound to the hotspot's address, advertising the same
 * service and reporting the same peers as NSD does elsewhere.
 */
class HotspotMdns(
    /** A device found on the hotspot: its service name, address, port and announced name. */
    private val onResolved: (serviceName: String, ip: String, port: Int, name: String?) -> Unit,
    private val onLost: (serviceName: String) -> Unit,
) {
    private var jmdns: JmDNS? = null

    /** Where it runs now; null when stopped. */
    @Volatile var address: String? = null
        private set

    /**
     * Advertises [serviceName] (with the TXT attribute name=[readableName]) on [port] at
     * [hotspot] and looks for the other devices there, skipping this one ([ownId]).
     * Blocking: call off the main thread.
     */
    @Synchronized
    fun start(hotspot: InetAddress, serviceName: String, port: Int, readableName: String, ownId: String) {
        if (address == hotspot.hostAddress) return
        stop()
        val dns = runCatching { JmDNS.create(hotspot, "paperclip-" + ownId.lowercase().filter { it.isLetterOrDigit() || it == '-' }) }
            .getOrElse {
                Log.w(TAG, "mDNS on the hotspot not started", it)
                return
            }
        jmdns = dns
        address = hotspot.hostAddress
        runCatching {
            dns.registerService(ServiceInfo.create(TYPE, serviceName, port, 0, 0, mapOf(ATTRIBUTE_NAME to readableName)))
        }.onFailure { Log.w(TAG, "Hotspot registration failed", it) }
        dns.addServiceListener(TYPE, object : ServiceListener {
            override fun serviceAdded(event: ServiceEvent) {
                if (ownId in event.name) return
                dns.requestServiceInfo(event.type, event.name, RESOLVE_TIMEOUT_MS)
            }

            override fun serviceRemoved(event: ServiceEvent) = onLost(event.name)

            override fun serviceResolved(event: ServiceEvent) {
                if (ownId in event.name) return
                val info = event.info ?: return
                val ip = info.inet4Addresses.firstOrNull()?.hostAddress ?: return
                if (ip == address) return
                onResolved(event.name, ip, info.port, info.getPropertyString(ATTRIBUTE_NAME))
            }
        })
        Log.i(TAG, "mDNS on the hotspot at ${hotspot.hostAddress}")
    }

    @Synchronized
    fun stop() {
        val dns = jmdns ?: return
        jmdns = null
        address = null
        runCatching {
            dns.unregisterAllServices()
            dns.close()
        }
    }

    companion object {
        private const val TAG = "HotspotMdns"
        private const val TYPE = "_paperclip-sync._tcp.local."
        private const val ATTRIBUTE_NAME = "name"
        private const val RESOLVE_TIMEOUT_MS = 5000L

        /** Interfaces of this phone's hotspot (as in localWifiAddress). */
        private val HOTSPOT_INTERFACE_PREFIXES = listOf("swlan", "ap")

        /** IPv4 of this phone's hotspot, when it is on. */
        fun hotspotAddress(): InetAddress? = runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback && HOTSPOT_INTERFACE_PREFIXES.any(it.name::startsWith) }
                .flatMap { it.inetAddresses.asSequence() }
                .firstOrNull { it is Inet4Address }
        }.getOrNull()
    }
}
