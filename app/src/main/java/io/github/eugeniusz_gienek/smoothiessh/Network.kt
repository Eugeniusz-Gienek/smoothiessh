package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Knows when the phone gets into another network: from Wi-Fi to mobile, back again, or out of a tunnel */
class Network(context: Context) {
    private val state = MutableStateFlow(0)

    /** Another number for every new network */
    val changes: StateFlow<Int> = state

    init {
        try {
            context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: android.net.Network) = state.update { it + 1 }
                },
            )
        } catch (e: RuntimeException) {
            // Some phones don't let an app do that, or only so many times. Then it only takes a bit longer to notice
            Log.w(Connection.TAG, "No news about the network", e)
        }
    }
}
