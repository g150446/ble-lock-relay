package io.github.blelockrelay.relay.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address

/**
 * The relay's Tailscale address, or null. Taken from the VPN network's own link properties (Tailscale is an
 * Android VPN), and only if that address is in 100.64.0.0/10, the range Tailscale assigns from. Both must hold:
 * a Wi-Fi or mobile address is never returned, so the server never listens there.
 */
class TailscaleAddressMonitor(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val _address = MutableStateFlow<String?>(null)
    val address: StateFlow<String?> = _address.asStateFlow()

    private val vpnAddresses = HashMap<Network, String>()
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized
    fun start() {
        if (callback != null) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) = update(network, lp)

            override fun onLost(network: Network) = update(network, null)
        }
        callback = cb
        cm.registerNetworkCallback(request, cb)
    }

    @Synchronized
    fun stop() {
        callback?.let { cm.unregisterNetworkCallback(it) }
        callback = null
        vpnAddresses.clear()
        _address.value = null
    }

    @Synchronized
    private fun update(network: Network, lp: LinkProperties?) {
        val addr = lp?.linkAddresses?.map { it.address }?.filterIsInstance<Inet4Address>()?.firstOrNull(::isTailscaleRange)
        if (addr == null) vpnAddresses.remove(network) else vpnAddresses[network] = addr.hostAddress!!
        // Android runs one VPN at a time; if two networks ever show up, pick one deterministically.
        _address.value = vpnAddresses.values.minOrNull()
    }

    companion object {
        /** 100.64.0.0/10 (CGNAT), which Tailscale uses for node addresses. */
        fun isTailscaleRange(a: Inet4Address): Boolean {
            val b = a.address
            return (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 0x40
        }
    }
}
