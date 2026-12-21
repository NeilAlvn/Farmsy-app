package app.farmsy.android.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/// Emits each time the device goes from no connection to a connection — the
/// Android twin of the NWPathMonitor loop in iOS DiscoverScreen. Needs
/// ACCESS_NETWORK_STATE, a normal permission granted at install.
fun connectionRestored(context: Context): Flow<Unit> = callbackFlow {
    val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    // Only touched on the callback thread once registered.
    var wasOnline = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!wasOnline) trySend(Unit)
            wasOnline = true
        }

        override fun onLost(network: Network) {
            wasOnline = false
        }
    }
    cm.registerDefaultNetworkCallback(callback)
    awaitClose { cm.unregisterNetworkCallback(callback) }
}
