package com.clearway.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class Transport { NONE, WIFI, ETHERNET }

data class NetState(val transport: Transport = Transport.NONE, val internet: Boolean = false, val level: Int = 0)

object NetStatus {
    private const val TAG = "Clearway"
    private val _state = MutableStateFlow(NetState())
    val state: StateFlow<NetState> = _state.asStateFlow()

    private var app: Context? = null
    private var cm: ConnectivityManager? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var receiver: BroadcastReceiver? = null
    private var poll: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var transport = Transport.NONE
    private var internet = false

    fun start(context: Context) {
        if (callback != null) return
        val ctx = context.applicationContext
        app = ctx
        val mgr = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        cm = mgr
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                transport = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
                    else -> Transport.NONE
                }
                internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                publish()
            }
            override fun onLost(network: Network) {
                transport = Transport.NONE
                internet = false
                publish()
            }
        }
        callback = cb
        runCatching { mgr.registerDefaultNetworkCallback(cb, android.os.Handler(android.os.Looper.getMainLooper())) }
            .onFailure { Log.w(TAG, "[net] register failed: ${it.javaClass.simpleName}") }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) = publish()
        }
        receiver = r
        runCatching { ctx.registerReceiver(r, IntentFilter(WifiManager.RSSI_CHANGED_ACTION)) }
        poll = scope.launch {
            while (true) {
                delay(NET_WIFI_POLL_MS)
                publish()
            }
        }
    }

    fun stop() {
        poll?.cancel(); poll = null
        callback?.let { runCatching { cm?.unregisterNetworkCallback(it) } }
        callback = null
        receiver?.let { runCatching { app?.unregisterReceiver(it) } }
        receiver = null
    }

    @Suppress("DEPRECATION")
    private fun wifiLevel(): Int {
        val wm = app?.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return 0
        val rssi = runCatching { wm.connectionInfo?.rssi }.getOrNull() ?: return 0
        return WifiManager.calculateSignalLevel(rssi, NET_WIFI_LEVELS).coerceIn(0, NET_WIFI_LEVELS - 1)
    }

    private fun publish() {
        val level = if (transport == Transport.WIFI) wifiLevel() else 0
        val n = NetState(transport, internet, level)
        if (n != _state.value) {
            _state.value = n
            Log.i(TAG, "[net] $n")
        }
    }
}
