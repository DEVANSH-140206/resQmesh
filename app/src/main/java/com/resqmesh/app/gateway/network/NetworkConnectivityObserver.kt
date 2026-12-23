package com.resqmesh.app.gateway.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

interface NetworkConnectivityObserver {
    fun isOnline(): Boolean
    fun observeNetworkState(): Flow<Boolean>
}

/**
 * Android system ConnectivityManager implementation compatible with API 23+.
 */
class AndroidNetworkConnectivityObserver(
    context: Context
) : NetworkConnectivityObserver {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    override fun isOnline(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun observeNetworkState(): Flow<Boolean> = callbackFlow {
        // Emit initial state
        trySend(isOnline())

        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
            }

            override fun onLost(network: Network) {
                trySend(isOnline())
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                trySend(hasInternet)
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        connectivityManager.registerNetworkCallback(request, networkCallback)

        awaitClose {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
                // Ignore if already unregistered
            }
        }
    }.distinctUntilChanged()
}

/**
 * Fake connectivity observer for deterministic unit testing.
 */
class FakeNetworkConnectivityObserver(
    initialOnline: Boolean = true
) : NetworkConnectivityObserver {

    private val _onlineFlow = MutableStateFlow(initialOnline)

    var isNetworkAvailable: Boolean
        get() = _onlineFlow.value
        set(value) {
            _onlineFlow.value = value
        }

    override fun isOnline(): Boolean = _onlineFlow.value

    override fun observeNetworkState(): Flow<Boolean> = _onlineFlow.asStateFlow()
}
