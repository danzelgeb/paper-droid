package dev.danzel.paperdroid.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NetworkStatus(val online: Boolean, val metered: Boolean, val vpn: Boolean, val dataSaver: Boolean = false)

/** Tracks connectivity; a change of the VPN state bumps [changes] so failed loads can retry. */
class NetworkMonitor(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val _status = MutableStateFlow(current())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    init {
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = update()
            override fun onLost(network: Network) = update()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = update()
        })
    }

    private fun update() {
        val n = current()
        val old = _status.value
        _status.value = n
        if (n.online && (!old.online || n.vpn != old.vpn)) _changes.value++
    }

    fun current(): NetworkStatus {
        val caps = cm.activeNetwork?.let(cm::getNetworkCapabilities)
        return NetworkStatus(
            online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            metered = cm.isActiveNetworkMetered,
            vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
            // Android's Data Saver is the counterpart of iOS Low Data Mode: sync always pauses (spec 01 §8.2)
            dataSaver = cm.isActiveNetworkMetered && cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED,
        )
    }

    val isOnline: Boolean get() = _status.value.online
}
