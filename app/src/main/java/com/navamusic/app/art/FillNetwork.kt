package com.navamusic.app.art

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

// Whether the background cover fill may use the network now: only over
// Wi-Fi (or Ethernet), never mobile data, and a VPN on top of Wi-Fi is fine.
// Android reports most VPNs as metered (the default for VPN apps), so the
// metered flag of the active network alone would stop the fill whenever a
// VPN is on; the transport under the VPN is what counts.
object FillNetwork {
    data class Net(val vpn: Boolean, val wifi: Boolean, val cellular: Boolean, val notMetered: Boolean)

    // active: the default network; others: every network the phone has.
    fun allowed(active: Net?, others: List<Net>): Boolean {
        active ?: return false
        if (!active.vpn) return active.wifi || (active.notMetered && !active.cellular)
        // Under a VPN: a Wi-Fi network is up and no mobile data is in use
        // (when both are up Android routes the VPN over Wi-Fi).
        return others.any { !it.vpn && it.wifi }
    }

    fun allowed(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        fun net(n: android.net.Network?): Net? {
            val c = cm.getNetworkCapabilities(n ?: return null) ?: return null
            return Net(
                vpn = c.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                wifi = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
                cellular = c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                notMetered = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            )
        }
        @Suppress("DEPRECATION")
        allowed(net(cm.activeNetwork), cm.allNetworks.mapNotNull { net(it) })
    }.getOrDefault(false)
}
