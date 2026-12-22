package com.masjiddigital.admin.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import kotlin.coroutines.resume

/**
 * Automatically connects the Admin Phone to the TV Box's local Wi-Fi Hotspot (Model 2)
 * using Android 10+ WifiNetworkSpecifier API and binds app traffic to that offline local network.
 */
class WifiAutoConnectHelper(context: Context) {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var activeCallback: ConnectivityManager.NetworkCallback? = null

    suspend fun connectToTvHotspot(ssid: String, password: String): Result<String?> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(
                IllegalStateException(
                    "Auto-connect Wi-Fi membutuhkan Android 10+. Sambungkan Wi-Fi HP secara manual ke SSID: $ssid (Password: $password) lalu coba lagi."
                )
            )
        }

        disconnect()

        val result = withTimeoutOrNull(25_000L) {
            suspendCancellableCoroutine { cont ->
                val specBuilder = WifiNetworkSpecifier.Builder().setSsid(ssid)
                if (password.isNotBlank()) {
                    specBuilder.setWpa2Passphrase(password)
                }

                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(specBuilder.build())
                    .build()

                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        cm.bindProcessToNetwork(network)
                        val gatewayIp = try {
                            cm.getLinkProperties(network)?.routes
                                ?.mapNotNull { it.gateway }
                                ?.firstOrNull { it is Inet4Address && !it.isAnyLocalAddress && !it.isLoopbackAddress }
                                ?.hostAddress
                        } catch (_: Exception) {
                            null
                        }
                        if (cont.isActive) cont.resume(Result.success(gatewayIp))
                    }

                    override fun onUnavailable() {
                        if (cont.isActive) {
                            cont.resume(
                                Result.failure(
                                    IllegalStateException("Gagal tersambung ke Hotspot TV ($ssid). Pastikan Hotspot TV aktif dan tekan Hubungkan pada dialog sistem.")
                                )
                            )
                        }
                    }
                }

                activeCallback = callback
                try {
                    cm.requestNetwork(request, callback)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(Result.failure(e))
                }

                cont.invokeOnCancellation { disconnect() }
            }
        }

        return result ?: Result.failure(
            IllegalStateException("Waktu koneksi ke Hotspot TV ($ssid) habis. Pastikan jarak HP dekat dengan TV Box.")
        )
    }

    fun disconnect() {
        try {
            cm.bindProcessToNetwork(null)
            activeCallback?.let { cm.unregisterNetworkCallback(it) }
        } catch (_: Exception) {
        }
        activeCallback = null
    }
}
