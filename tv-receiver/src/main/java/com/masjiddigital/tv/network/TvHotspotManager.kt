package com.masjiddigital.tv.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.net.NetworkInterface

data class TvHotspotState(
    val isActive: Boolean = false,
    val ssid: String = "",
    val password: String = "",
    val hostIp: String = "192.168.43.1",
    val errorMessage: String? = null
)

/**
 * Manages Model 2 (TV Box as Local-Only Hotspot) on Android 8.0+ (API 26+).
 * Provides SSID, Password, and local gateway IP so Mobile Admin can auto-connect via QR.
 */
class TvHotspotManager(private val context: Context) {
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    @Volatile var currentState: TvHotspotState = TvHotspotState()
        private set

    fun isLocalOnlyHotspotSupported(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && wifiManager != null

    @SuppressLint("MissingPermission")
    fun startTvHotspot(onResult: (TvHotspotState) -> Unit) {
        if (reservation != null && currentState.isActive) {
            onResult(currentState)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || wifiManager == null) {
            val st = TvHotspotState(
                isActive = false,
                errorMessage = "Perangkat TV Box ini di bawah Android 8.0 atau tidak memiliki modul Wi-Fi Hotspot."
            )
            currentState = st
            onResult(st)
            return
        }

        try {
            wifiManager.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                    reservation = res
                    val (ssid, pass) = extractCredentials(res)
                    val handler = Handler(Looper.getMainLooper())
                    // LocalOnlyHotspot interface IP may take 300-800ms to be assigned by netd
                    fun publishWithRetry(attempt: Int) {
                        val ip = detectHotspotIp()
                        if (ip != "127.0.0.1" || attempt >= 5) {
                            val finalIp = if (ip != "127.0.0.1") ip else "192.168.43.1"
                            val st = TvHotspotState(
                                isActive = true,
                                ssid = ssid,
                                password = pass,
                                hostIp = finalIp
                            )
                            currentState = st
                            onResult(st)
                        } else {
                            handler.postDelayed({ publishWithRetry(attempt + 1) }, 250L)
                        }
                    }
                    handler.postDelayed({ publishWithRetry(0) }, 300L)
                }

                override fun onStopped() {
                    reservation = null
                    currentState = TvHotspotState(isActive = false)
                    onResult(currentState)
                }

                override fun onFailed(reason: Int) {
                    reservation = null
                    val msg = when (reason) {
                        ERROR_NO_CHANNEL -> "Gagal mengaktifkan Hotspot TV (tidak ada kanal Wi-Fi tersedia)."
                        ERROR_TETHERING_DISALLOWED -> "Hotspot dinonaktifkan oleh kebijakan sistem TV Box."
                        ERROR_INCOMPATIBLE_MODE -> "Matikan Wi-Fi tethering lain terlebih dahulu lalu coba lagi."
                        else -> "Hotspot TV gagal dimulai (kode $reason). Gunakan Hotspot Sistem TV atau Model 1 (HP Hotspot)."
                    }
                    currentState = TvHotspotState(isActive = false, errorMessage = msg)
                    onResult(currentState)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (se: SecurityException) {
            currentState = TvHotspotState(
                isActive = false,
                errorMessage = "Izin Lokasi / Perangkat Wi-Fi Sekitar diperlukan untuk mengaktifkan Hotspot TV."
            )
            onResult(currentState)
        } catch (e: Exception) {
            currentState = TvHotspotState(
                isActive = false,
                errorMessage = "Hotspot TV tidak didukung pada perangkat ini: ${e.message}"
            )
            onResult(currentState)
        }
    }

    fun stopTvHotspot() {
        try {
            reservation?.close()
        } catch (_: Exception) {
        }
        reservation = null
        currentState = TvHotspotState(isActive = false)
    }

    @Suppress("DEPRECATION")
    private fun extractCredentials(res: WifiManager.LocalOnlyHotspotReservation): Pair<String, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val softAp = res.softApConfiguration
            val ssid = softAp.ssid?.removeSurrounding("\"") ?: "MasjidDigital-TV"
            val pass = softAp.passphrase ?: ""
            return ssid to pass
        }
        val cfg = res.wifiConfiguration
        val ssid = cfg?.SSID?.removeSurrounding("\"") ?: "MasjidDigital-TV"
        val pass = cfg?.preSharedKey?.removeSurrounding("\"") ?: ""
        return ssid to pass
    }

    fun refreshHostIp(): String {
        val ip = detectHotspotIp()
        val finalIp = if (ip != "127.0.0.1") ip else currentState.hostIp
        if (currentState.isActive && finalIp != currentState.hostIp) {
            currentState = currentState.copy(hostIp = finalIp)
        }
        return finalIp
    }

    private fun detectHotspotIp(): String {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                if (name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") || name == "wlan1" || name.startsWith("p2p")) {
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (!ip.startsWith("169.254.")) return ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return NetworkUtils.getLocalIpv4Address()
    }
}
