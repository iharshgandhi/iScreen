package io.github.seancheung.airplayer.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log

class NsdServiceManager(private val ctx: Context) {

    private val nsdManager = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var multicastLock: WifiManager.MulticastLock? = null
    private var raopRegistration: NsdManager.RegistrationListener? = null
    private val airplayRegistrations = mutableListOf<NsdManager.RegistrationListener>()
    @Volatile private var generation = 0
    var onError: ((String) -> Unit)? = null

    fun acquireMulticastLock(): Boolean {
        return try {
            val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifi == null) {
                Log.w(TAG, "WifiManager unavailable; continuing without multicast lock (Ethernet may still work)")
                false
            } else {
                multicastLock = wifi.createMulticastLock("airplay_mdns").apply {
                    setReferenceCounted(false)
                    acquire()
                }
                true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Multicast lock unavailable; continuing", e)
            false
        }
    }

    fun registerRaop(serviceName: String, port: Int, txtRecords: Map<String, String>) {
        val gen = generation
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            serviceType = "_raop._tcp"
            this.port = port
            txtRecords.forEach { (k, v) -> setAttribute(k, v) }
        }

        raopRegistration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                if (gen != generation) return
                Log.i(TAG, "RAOP registered: ${info.serviceName}")
            }
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                if (gen != generation) return
                Log.e(TAG, "RAOP registration failed: $code")
                onError?.invoke("nsd_raop_failed:$code")
            }
            override fun onServiceUnregistered(info: NsdServiceInfo) {
                Log.i(TAG, "RAOP unregistered")
            }
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {
                Log.e(TAG, "RAOP unregister failed: $code")
            }
        }
        try {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, raopRegistration)
        } catch (e: Exception) {
            Log.e(TAG, "RAOP registerService threw", e)
            if (gen == generation) onError?.invoke("nsd_raop_exception")
        }
    }

    fun registerAirplay(serviceName: String, port: Int, txtRecords: Map<String, String>) {
        val gen = generation
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            serviceType = "_airplay._tcp"
            this.port = port
            txtRecords.forEach { (k, v) -> setAttribute(k, v) }
        }

        val airplayRegistration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                if (gen != generation) return
                Log.i(TAG, "AirPlay registered: ${info.serviceName}")
            }
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                if (gen != generation) return
                Log.e(TAG, "AirPlay registration failed: $code")
                onError?.invoke("nsd_airplay_failed:$code")
            }
            override fun onServiceUnregistered(info: NsdServiceInfo) {
                Log.i(TAG, "AirPlay unregistered")
            }
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {
                Log.e(TAG, "AirPlay unregister failed: $code")
            }
        }
        try {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, airplayRegistration)
            airplayRegistrations.add(airplayRegistration)
        } catch (e: Exception) {
            Log.e(TAG, "AirPlay registerService threw", e)
            if (gen == generation) onError?.invoke("nsd_airplay_exception")
        }
    }

    fun unregisterAll() {
        generation++
        raopRegistration?.let {
            try { nsdManager.unregisterService(it) } catch (_: Exception) {}
            raopRegistration = null
        }
        airplayRegistrations.forEach {
            try { nsdManager.unregisterService(it) } catch (_: Exception) {}
        }
        airplayRegistrations.clear()
    }

    fun release() {
        unregisterAll()
        multicastLock?.release()
        multicastLock = null
    }

    companion object {
        private const val TAG = "NsdServiceManager"
    }
}
