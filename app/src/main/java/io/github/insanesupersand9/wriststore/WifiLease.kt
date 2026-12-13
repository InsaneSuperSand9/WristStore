package io.github.insanesupersand9.wriststore

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Wear OS routes traffic over the phone's Bluetooth by default, which is slow.
 * For big downloads Google recommends explicitly requesting Wi-Fi.
 * Hold the lease during the download, then release() so Wi-Fi can sleep again.
 */
class WifiLease(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val result = CompletableDeferred<Network>()
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            result.complete(network)
        }
    }

    /** Returns a Wi-Fi network, or null if none showed up in time (then use the default route). */
    suspend fun acquire(timeoutMs: Long): Network? {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        try {
            cm.requestNetwork(request, callback)
            registered = true
        } catch (e: RuntimeException) {
            return null
        }
        val network = withTimeoutOrNull(timeoutMs) { result.await() }
        if (network == null) release()
        return network
    }

    fun release() {
        if (!registered) return
        registered = false
        runCatching { cm.unregisterNetworkCallback(callback) }
    }
}
