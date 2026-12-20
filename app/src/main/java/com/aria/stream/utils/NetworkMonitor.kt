package com.aria.stream.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the phone has a network it can actually use.
 *
 * Without this the app only learns that the connection is gone when a socket
 * finally dies, twenty to thirty-five seconds in, and until then the screen
 * shows a shimmer with nothing wrong on it. Android knows sooner, so it is
 * asked once at startup and then listened to.
 *
 * Only the "can we reach the internet" question is answered here. Retrying is
 * still the screen's own business.
 */
object NetworkMonitor {

    private val _online = MutableStateFlow(true)

    /** True while a validated network is up. Starts optimistic: the first
     *  callback or the startup check corrects it within a moment. */
    val online: StateFlow<Boolean> = _online.asStateFlow()

    private var started = false

    fun start(context: Context) {
        if (started) return
        val manager = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        _online.value = hasNetwork(manager)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _online.value = true
            }

            override fun onLost(network: Network) {
                _online.value = hasNetwork(manager)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities
            ) {
                _online.value =
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
        }
        // A device that refuses the callback (rare, and some OEM builds do)
        // keeps the startup answer instead of crashing the app.
        started = runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
    }

    private fun hasNetwork(manager: ConnectivityManager): Boolean {
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
