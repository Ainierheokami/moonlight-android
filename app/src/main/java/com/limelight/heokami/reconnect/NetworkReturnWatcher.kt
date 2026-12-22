package com.limelight.heokami.reconnect

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import com.limelight.LimeLog

/**
 * Tells once when the phone gets a network it did not have when the watch began (Wi-Fi is back,
 * or mobile data took over), so that a waiting reconnect need not sit out its delay.
 */
class NetworkReturnWatcher(context: Context, private val onReturn: Runnable) {
    private val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val main = Handler(Looper.getMainLooper())
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        stop()
        val cm = manager ?: return
        // Registering reports every network that is already there; those are not news.
        @Suppress("DEPRECATION")
        val known = cm.allNetworks.toMutableSet()
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (synchronized(known) { !known.add(network) }) return
                main.post {
                    if (callback !== this) return@post
                    stop()
                    LimeLog.info("Reconnect: a network is back, not waiting any longer")
                    onReturn.run()
                }
            }

            override fun onLost(network: Network) {
                synchronized(known) { known.remove(network) }
            }
        }
        callback = watch
        try {
            cm.registerNetworkCallback(NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED).build(), watch)
        } catch (e: RuntimeException) {
            callback = null
            LimeLog.warning("Reconnect: cannot watch the network: $e")
        }
    }

    /** Whether the phone is on any network now. False also while it only serves a hotspot. */
    @Suppress("DEPRECATION")
    fun hasNetwork(): Boolean = manager?.activeNetworkInfo?.isConnected == true

    fun stop() {
        val watch = callback ?: return
        callback = null
        try {
            manager?.unregisterNetworkCallback(watch)
        } catch (e: IllegalArgumentException) {
            // Already gone
        }
    }
}
