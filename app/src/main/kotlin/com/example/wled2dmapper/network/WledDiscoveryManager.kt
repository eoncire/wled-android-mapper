package com.example.wled2dmapper.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.example.wled2dmapper.model.WledDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executor

/**
 * Discovers WLED controllers on the local Wi-Fi network using:
 *  1. Android NsdManager mDNS browsing (_wled._tcp and WLED-named _http._tcp)
 *  2. Fast concurrent /24 LAN subnet sweep fallback for routers blocking mDNS multicast
 */
class WledDiscoveryManager(
    private val context: Context,
    private val wledClient: WledClient,
) {
    private val discoveredMap = ConcurrentHashMap<String, WledDevice>()

    fun getCachedDevices(): List<WledDevice> =
        discoveredMap.values.sortedBy { it.name.lowercase() }

    suspend fun discover(
        subnetScan: Boolean = false,
        onProgress: ((String) -> Unit)? = null,
    ): List<WledDevice> = withContext(Dispatchers.IO) {
        val candidates = CopyOnWriteArraySet<String>()
        discoveredMap.values.forEach { dev ->
            if (dev.ip.isNotBlank()) candidates.add(dev.ip)
        }

        // Phase 1: Android NsdManager mDNS burst for _wled._tcp & _http._tcp
        onProgress?.invoke("Listening for WLED mDNS (_wled._tcp)…")
        val mdnsCandidates = runNsdBurst(durationMs = 2500L)
        candidates.addAll(mdnsCandidates)

        // Probe all mDNS + cached candidates concurrently
        coroutineScope {
            candidates.map { ip ->
                async {
                    probeAndStore(ip, source = "mdns", timeoutMs = 1800L)
                }
            }.awaitAll()
        }

        // Phase 2: Optional /24 LAN subnet sweep fallback
        if (subnetScan) {
            val localIps = getPrivateLanIpv4Addresses()
            val prefixes = localIps.map { ip ->
                ip.split('.').take(3).joinToString(".")
            }.distinct()

            val ipsToProbe = buildList {
                for (prefix in prefixes) {
                    for (last in 1..254) {
                        val ip = "$prefix.$last"
                        if (ip !in localIps) add(ip)
                    }
                }
            }

            if (ipsToProbe.isNotEmpty()) {
                onProgress?.invoke("Sweeping /24 subnet (${prefixes.joinToString(", ")}.x)…")
                val semaphore = Semaphore(45)
                coroutineScope {
                    ipsToProbe.map { ip ->
                        async {
                            semaphore.withPermit {
                                probeAndStore(ip, source = "subnet", timeoutMs = 650L)
                            }
                        }
                    }.awaitAll()
                }
            }
        }

        getCachedDevices()
    }

    private suspend fun probeAndStore(host: String, source: String, timeoutMs: Long) {
        try {
            val dev = wledClient.probeWledInfo(host, timeoutMs = timeoutMs, source = source)
            val key = dev.mac ?: dev.ip
            discoveredMap[key] = dev
        } catch (_: Exception) {
            // Host is not a WLED device or unreachable
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun runNsdBurst(durationMs: Long): Set<String> {
        val foundIps = CopyOnWriteArraySet<String>()
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return foundIps
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = try {
            wifiManager?.createMulticastLock("wled_mapper_mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            null
        }

        // Use a non-terminating IO executor so late NsdManager unregister callbacks never throw RejectedExecutionException
        val ioExecutor = Dispatchers.IO.asExecutor()
        val safeResolveExecutor = Executor { runnable ->
            runCatching { ioExecutor.execute(runnable) }
        }
        val activeCallbacks = CopyOnWriteArrayList<Any>()

        fun resolveCandidate(serviceInfo: NsdServiceInfo) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val cb = object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                        override fun onServiceUpdated(info: NsdServiceInfo) {
                            info.hostAddresses
                                .filterIsInstance<Inet4Address>()
                                .firstOrNull()
                                ?.hostAddress
                                ?.let { foundIps.add(it) }
                        }
                        override fun onServiceLost() {}
                        override fun onServiceInfoCallbackUnregistered() {}
                    }
                    activeCallbacks += cb
                    nsdManager.registerServiceInfoCallback(serviceInfo, safeResolveExecutor, cb)
                } else {
                    nsdManager.resolveService(
                        serviceInfo,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                val addr = info.host?.hostAddress
                                if (addr != null && isPrivateLanIp(addr)) {
                                    foundIps.add(addr)
                                }
                            }
                        },
                    )
                }
            } catch (_: Exception) {
                // Ignore individual resolve errors
            }
        }

        val wledListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                resolveCandidate(service)
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }

        val httpListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                val name = service.serviceName.orEmpty().lowercase()
                if (name.contains("wled")) {
                    resolveCandidate(service)
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }

        try {
            runCatching { nsdManager.discoverServices("_wled._tcp.", NsdManager.PROTOCOL_DNS_SD, wledListener) }
            runCatching { nsdManager.discoverServices("_http._tcp.", NsdManager.PROTOCOL_DNS_SD, httpListener) }
            delay(durationMs)
        } finally {
            runCatching { nsdManager.stopServiceDiscovery(wledListener) }
            runCatching { nsdManager.stopServiceDiscovery(httpListener) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                for (cb in activeCallbacks) {
                    if (cb is NsdManager.ServiceInfoCallback) {
                        runCatching { nsdManager.unregisterServiceInfoCallback(cb) }
                    }
                }
            }
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }
        return foundIps
    }

    private fun getPrivateLanIpv4Addresses(): List<String> {
        val result = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return result
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (isPrivateLanIp(ip)) {
                            result += ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result.distinct()
    }

    companion object {
        private val PRIVATE_192 = Regex("^192\\.168\\.\\d+\\.\\d+$")
        private val PRIVATE_10 = Regex("^10\\.\\d+\\.\\d+\\.\\d+$")
        private val PRIVATE_172 = Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.\\d+\\.\\d+$")

        fun isPrivateLanIp(ip: String): Boolean =
            PRIVATE_192.matches(ip) || PRIVATE_10.matches(ip) || PRIVATE_172.matches(ip)
    }
}
