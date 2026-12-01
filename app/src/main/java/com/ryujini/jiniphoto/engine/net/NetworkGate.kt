package com.ryujini.jiniphoto.engine.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** 지금 네트워크가 '요금 걱정 없는' 연결(와이파이 등)인지. */
interface NetworkGate {
    fun isUnmetered(): Boolean
}

class AndroidNetworkGate(private val context: Context) : NetworkGate {

    override fun isUnmetered(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val notMetered = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return hasInternet && notMetered
    }
}
