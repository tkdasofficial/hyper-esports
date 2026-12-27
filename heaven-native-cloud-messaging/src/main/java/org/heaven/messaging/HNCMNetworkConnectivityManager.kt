package org.heaven.messaging

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors validated internet connectivity using Android's supported ConnectivityManager API.
 * Never treats raw Wi-Fi/cellular association as proof of internet reachability — checks both
 * NET_CAPABILITY_INTERNET and NET_CAPABILITY_VALIDATED.
 */
class HNCMNetworkConnectivityManager(
    context: Context,
    private val onValidatedConnectivityRestored: () -> Unit
) {
    private val connectivityManager: ConnectivityManager =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    private val _hasValidatedInternet = MutableStateFlow(checkValidatedInternet())
    val hasValidatedInternet: StateFlow<Boolean> = _hasValidatedInternet.asStateFlow()

    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val validated = checkValidatedInternet()
            updateState(validated)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            updateState(validated)
        }

        override fun onLost(network: Network) {
            updateState(checkValidatedInternet())
        }
    }

    fun start() {
        if (registered) return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, callback)
            registered = true
        }
        _hasValidatedInternet.value = checkValidatedInternet()
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        registered = false
    }

    fun checkValidatedInternet(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun updateState(nowValidated: Boolean) {
        val wasValidated = _hasValidatedInternet.value
        _hasValidatedInternet.value = nowValidated
        if (nowValidated && !wasValidated) {
            onValidatedConnectivityRestored()
        }
    }
}
