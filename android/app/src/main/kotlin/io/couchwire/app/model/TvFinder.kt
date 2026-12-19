package io.couchwire.app.model

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import java.net.Inet4Address
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** LG TVs announce themselves for AirPlay on the home network: listed here by name, with their address. */
class TvFinder(context: Context) {
    data class Found(val name: String, val ip: String)

    private val nsd = context.getSystemService(NsdManager::class.java)
    private val _found = MutableStateFlow<List<Found>>(emptyList())
    val found: StateFlow<List<Found>> = _found.asStateFlow()
    private val executor = Executors.newSingleThreadExecutor()
    private var listener: NsdManager.DiscoveryListener? = null
    private val callbacks = mutableListOf<NsdManager.ServiceInfoCallback>()
    /** Before Android 14 one resolve runs at a time: the others wait here. */
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    fun start() {
        if (listener != null) return
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "TV search didn't start ($errorCode)")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (_found.value.any { it.name == serviceInfo.serviceName }) return
                resolve(serviceInfo)
            }
        }
        listener = discovery
        nsd.discoverServices("_airplay._tcp", NsdManager.PROTOCOL_DNS_SD, discovery)
    }

    fun stop() {
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            synchronized(callbacks) {
                callbacks.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } }
                callbacks.clear()
            }
        }
    }

    private fun add(name: String, ip: String) {
        synchronized(this) {
            if (_found.value.none { it.ip == ip }) _found.value = _found.value + Found(name, ip)
        }
    }

    private fun resolve(service: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    serviceInfo.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress?.let {
                        add(serviceInfo.serviceName, it)
                    }
                }
                override fun onServiceLost() = Unit
                override fun onServiceInfoCallbackUnregistered() = Unit
            }
            synchronized(callbacks) { callbacks += callback }
            runCatching { nsd.registerServiceInfoCallback(service, executor, callback) }
        } else {
            synchronized(queue) {
                queue.addLast(service)
                if (resolving) return
                resolving = true
            }
            resolveNext()
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val next = synchronized(queue) {
            queue.removeFirstOrNull().also { if (it == null) resolving = false }
        } ?: return
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = resolveNext()
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                (serviceInfo.host as? Inet4Address)?.hostAddress?.let { add(serviceInfo.serviceName, it) }
                resolveNext()
            }
        })
    }
}
