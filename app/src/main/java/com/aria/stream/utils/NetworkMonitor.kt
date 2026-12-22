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

    /** The same answer, for code that cannot collect a flow. */
    val isOnline: Boolean get() = _online.value

    private val _onWifi = MutableStateFlow(false)

    /**
     * True while the default network is Wi-Fi (or wired ethernet, which is
     * likewise unmetered). The download queue reads this for the
     * "التنزيل عبر الواي فاي فقط" setting: mobile data holds the queue,
     * Wi-Fi lets it run.
     */
    val onWifi: StateFlow<Boolean> = _onWifi.asStateFlow()

    /** The same answer, for code that cannot collect a flow. */
    val isOnWifi: Boolean get() = _onWifi.value

    /** How long the guard may hold calls after the last real attempt. */
    private const val ATTEMPT_WINDOW_MS = 30_000L

    /** Last moment a guarded call was actually let out to the network. */
    private val lastAttemptAt = java.util.concurrent.atomic.AtomicLong(0L)

    /** Set by a tap on retry: the next guarded call always goes out. */
    private val retryRequested = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Whether a guarded call may go out now.
     *
     * VALIDATED is what the screens display, never a hard gate on the call: a
     * VPN, or a hotspot that swallows the captive-portal check, still has a
     * working connection, and refusing every request there would leave the app
     * blank while the internet is fine. So one real attempt is let through every
     * [ATTEMPT_WINDOW_MS], and a retry tap is always let through.
     */
    fun attemptAllowed(): Boolean {
        val now = System.currentTimeMillis()
        if (_online.value) {
            lastAttemptAt.set(now)
            return true
        }
        if (retryRequested.getAndSet(false)) {
            lastAttemptAt.set(now)
            return true
        }
        if (now - lastAttemptAt.get() >= ATTEMPT_WINDOW_MS) {
            lastAttemptAt.set(now)
            return true
        }
        return false
    }

    /** A tap on retry is a real attempt, whatever the monitor believes. */
    fun requestRetry() {
        retryRequested.set(true)
    }

    /** One line for "there is no network", used by every screen and by the
     *  HTTP layer, so the app never says it two different ways. */
    const val OFFLINE_MESSAGE = "لا يوجد اتصال بالإنترنت، تحقق من الشبكة وحاول مرة أخرى"

    private var started = false

    fun start(context: Context) {
        if (started) return
        val manager = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        _online.value = hasNetwork(manager)
        _onWifi.value = hasWifi(manager)
        val callback = object : ConnectivityManager.NetworkCallback() {
            // A network appearing is not a network that works: a captive portal
            // answers onAvailable before it has passed validation. Only the
            // capabilities callback, which reports VALIDATED, counts as online.

            override fun onLost(network: Network) {
                _online.value = hasNetwork(manager)
                _onWifi.value = hasWifi(manager)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities
            ) {
                _online.value =
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                _onWifi.value = capabilities.isWifiLike()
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

    private fun hasWifi(manager: ConnectivityManager): Boolean {
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.isWifiLike()
    }

    private fun NetworkCapabilities.isWifiLike(): Boolean =
        hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}

/**
 * Thrown by the HTTP layer when the phone says there is no network at all, so a
 * call fails in a moment instead of waiting out a connect and a read timeout.
 */
class NoNetworkException : java.io.IOException(NetworkMonitor.OFFLINE_MESSAGE)
