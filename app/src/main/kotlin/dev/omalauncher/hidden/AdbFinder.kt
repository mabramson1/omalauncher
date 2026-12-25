package dev.omalauncher.hidden

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.InetAddress
import java.net.NetworkInterface

internal class AdbFinder(
    context: Context,
    private val log: (String) -> Unit,
) {
    class Found(
        val host: InetAddress,
        val port: Int,
    )

    private val nsd = context.getSystemService(NsdManager::class.java)
    private val searches = ArrayList<Search>()

    private val pairingAt = MutableStateFlow<Found?>(null)
    val pairing: StateFlow<Found?> = pairingAt

    private val debuggingAt = MutableStateFlow<Found?>(null)
    val debugging: StateFlow<Found?> = debuggingAt

    fun start() {
        if (searches.isNotEmpty()) return
        searches += Search("_adb-tls-pairing._tcp", pairingAt)
        searches += Search("_adb-tls-connect._tcp", debuggingAt)
        for (s in searches) nsd.discoverServices(s.type, NsdManager.PROTOCOL_DNS_SD, s)
    }

    fun stop() {
        for (s in searches) runCatching { nsd.stopServiceDiscovery(s) }
        searches.clear()
        pairingAt.value = null
        debuggingAt.value = null
    }

    private fun ours(host: InetAddress?): Boolean =
        host != null && runCatching { host.isLoopbackAddress || NetworkInterface.getByInetAddress(host) != null }.getOrDefault(false)

    private inner class Search(
        val type: String,
        private val at: MutableStateFlow<Found?>,
    ) : NsdManager.DiscoveryListener {
        private var name: String? = null

        override fun onDiscoveryStarted(serviceType: String) = Unit

        override fun onDiscoveryStopped(serviceType: String) = Unit

        override fun onStartDiscoveryFailed(
            serviceType: String,
            errorCode: Int,
        ) = log("looking for $type failed: $errorCode")

        override fun onStopDiscoveryFailed(
            serviceType: String,
            errorCode: Int,
        ) = Unit

        @Suppress("DEPRECATION")
        override fun onServiceFound(service: NsdServiceInfo) {
            nsd.resolveService(
                service,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(
                        info: NsdServiceInfo,
                        errorCode: Int,
                    ) = log("resolving $type failed: $errorCode")

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host
                        if (!ours(host)) return log("$type of another device")
                        name = info.serviceName
                        at.value = Found(host, info.port)
                        log("$type found")
                    }
                },
            )
        }

        override fun onServiceLost(service: NsdServiceInfo) {
            if (service.serviceName != name) return
            at.value = null
            log("$type gone")
        }
    }
}
