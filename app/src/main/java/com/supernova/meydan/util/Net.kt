package com.supernova.meydan.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper

/**
 * Online / offline. Screens use isOnline for the offline banner; MeydanApp
 * listens for the network coming back and starts a sync right away.
 */
object Net {

    private lateinit var cm: ConnectivityManager
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<(Boolean) -> Unit>()

    fun init(context: Context, onBackOnline: () -> Unit) {
        cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onBackOnline()
                main.post { listeners.toList().forEach { it(true) } }
            }

            override fun onLost(network: Network) {
                main.post { listeners.toList().forEach { it(isOnline) } }
            }
        })
    }

    /**
     * Any network that can carry traffic. (Not "validated": on a hotspot with
     * no real internet the phone can still reach the laptop's XAMPP.)
     */
    val isOnline: Boolean
        get() {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

    fun listen(listener: (Boolean) -> Unit) {
        listeners.add(listener)
    }

    fun unlisten(listener: (Boolean) -> Unit) {
        listeners.remove(listener)
    }
}
