package dev.cluvex.zedsecure.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread

object UnderlyingNetwork {
    private val handler by lazy { Handler(HandlerThread("zed-networks").apply { start() }.looper) }

    private val request: NetworkRequest
        get() = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

    fun watch(context: Context, callback: ConnectivityManager.NetworkCallback): Result<Unit> = runCatching {
        val cm = checkNotNull(context.getSystemService(ConnectivityManager::class.java)) { "no connectivity service" }
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> cm.registerBestMatchingNetworkCallback(request, callback, handler)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> cm.requestNetwork(request, callback, handler)
            else -> cm.registerDefaultNetworkCallback(callback)
        }
    }

    fun unwatch(context: Context, callback: ConnectivityManager.NetworkCallback) {
        runCatching { context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback) }
    }
}
