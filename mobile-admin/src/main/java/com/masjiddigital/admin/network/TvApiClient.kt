package com.masjiddigital.admin.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.masjiddigital.shared.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.*
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL

class TvApiClient(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * Automatically detects active connection method:
     * 1. Wi-Fi LAN
     * 2. Mobile Hotspot (when Wi-Fi client is off but hotspot interface ap/wlan/swlan is active)
     * 3. Bluetooth fallback
     */
    fun detectActiveConnectionMethod(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = cm?.activeNetwork
        val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            return ConnectionMethod.WIFI_LAN
        }
        // Check if phone is hosting a Wi-Fi Hotspot (ap0 / swlan0 / wlan1)
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (iface.isUp && !iface.isLoopback) {
                    val name = iface.name.lowercase()
                    if (name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") || name == "wlan1") {
                        return ConnectionMethod.HOTSPOT
                    }
                }
            }
        } catch (_: Exception) {
        }
        return ConnectionMethod.WIFI_LAN
    }

    suspend fun checkHealth(hostIp: String, port: Int): Result<DeviceHealthResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val (code, body) = getRequest("http://$hostIp:$port/api/v1/health", null)
            if (code != 200) error("TV Box tidak merespons (HTTP $code). Pastikan HP dan TV berada pada jaringan Wi-Fi/Hotspot yang sama.")
            json.decodeFromString<DeviceHealthResponse>(body)
        }
    }

    suspend fun requestPairing(
        hostIp: String,
        port: Int,
        body: PairRequestBody
    ): Result<PairRequestResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.encodeToString(body)
            val (code, resp) = postJson("http://$hostIp:$port/api/v1/pair/request", payload, null)
            val parsed = json.decodeFromString<PairRequestResponse>(resp)
            if (code !in 200..299 && parsed.status != "EXPIRED") {
                error("Gagal meminta pairing (HTTP $code): ${parsed.message}")
            }
            parsed
        }
    }

    suspend fun pollPairStatus(hostIp: String, port: Int, sessionId: String): Result<PairStatusResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (code, resp) = getRequest("http://$hostIp:$port/api/v1/pair/status?sessionId=$sessionId", null)
                if (code != 200) error("Gagal cek status pairing (HTTP $code)")
                json.decodeFromString<PairStatusResponse>(resp)
            }
        }

    suspend fun getManifest(hostIp: String, port: Int, token: String): Result<SyncManifestResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (code, resp) = getRequest("http://$hostIp:$port/api/v1/sync/manifest", token)
                if (code == 401) error("UNAUTHORIZED")
                if (code != 200) error("Gagal membaca manifest TV (HTTP $code)")
                json.decodeFromString<SyncManifestResponse>(resp)
            }
        }

    suspend fun getSnapshot(hostIp: String, port: Int, token: String): Result<SyncSnapshotResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (code, resp) = getRequest("http://$hostIp:$port/api/v1/sync/snapshot", token)
                if (code == 401) error("UNAUTHORIZED")
                if (code != 200) error("Gagal memuat data dari TV (HTTP $code)")
                json.decodeFromString<SyncSnapshotResponse>(resp)
            }
        }

    suspend fun stageData(
        hostIp: String,
        port: Int,
        token: String,
        request: SyncStageDataRequest
    ): Result<SyncStageResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.encodeToString(request)
            val (code, resp) = postJson("http://$hostIp:$port/api/v1/sync/stage-data", payload, token)
            if (code == 401) error("UNAUTHORIZED")
            json.decodeFromString<SyncStageResponse>(resp)
        }
    }

    /**
     * Opens an HTTP connection explicitly bound to the active Wi-Fi network when available.
     * Crucial on Android 10-15: prevents Android from routing offline Wi-Fi / TV Hotspot requests
     * over 4G/5G Mobile Data when the local Wi-Fi has no internet access!
     */
    @Suppress("DEPRECATION")
    private fun openLocalConnection(urlStr: String): HttpURLConnection {
        val url = URL(urlStr)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            try {
                // First prefer bound process network (e.g. TV Hotspot via WifiNetworkSpecifier)
                val bound = cm.boundNetworkForProcess
                if (bound != null) {
                    return bound.openConnection(url) as HttpURLConnection
                }
                // Next find any connected Wi-Fi network (even without internet validation!)
                val wifiNet: Network? = cm.allNetworks.firstOrNull { net ->
                    val caps = cm.getNetworkCapabilities(net)
                    caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                }
                if (wifiNet != null) {
                    return wifiNet.openConnection(url) as HttpURLConnection
                }
            } catch (_: Exception) {
            }
        }
        return url.openConnection() as HttpURLConnection
    }

    suspend fun stageMediaFile(
        hostIp: String,
        port: Int,
        token: String,
        batchId: String,
        media: MediaAssetDto,
        file: File,
        onBytesSent: (Long, Long) -> Unit
    ): Result<MediaStageResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openLocalConnection("http://${hostIp.trim()}:$port/api/v1/sync/stage-media").apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 60_000
                doOutput = true
                setFixedLengthStreamingMode(file.length())
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", media.mimeType)
                setRequestProperty("X-Sync-Batch-Id", batchId)
                setRequestProperty("X-Media-Id", media.id)
                setRequestProperty("X-File-Name", media.fileName)
                setRequestProperty("X-Mime-Type", media.mimeType)
                setRequestProperty("X-Sha256", media.sha256)
            }

            try {
                val total = file.length()
                var sent = 0L
                BufferedOutputStream(conn.outputStream).use { out ->
                    FileInputStream(file).use { input ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            out.write(buf, 0, read)
                            sent += read
                            onBytesSent(sent, total)
                        }
                    }
                    out.flush()
                }

                val code = conn.responseCode
                val respText = readResponseText(conn)
                if (code == 401) error("UNAUTHORIZED")
                json.decodeFromString<MediaStageResponse>(respText)
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun commitBatch(hostIp: String, port: Int, token: String, batchId: String): Result<SyncCommitResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = json.encodeToString(SyncCommitRequest(batchId))
                val (code, resp) = postJson("http://$hostIp:$port/api/v1/sync/commit", payload, token)
                if (code == 401) error("UNAUTHORIZED")
                json.decodeFromString<SyncCommitResponse>(resp)
            }
        }

    suspend fun abortBatch(hostIp: String, port: Int, token: String, batchId: String) = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.encodeToString(SyncCommitRequest(batchId))
            postJson("http://$hostIp:$port/api/v1/sync/abort", payload, token)
        }
    }

    suspend fun syncTime(hostIp: String, port: Int, token: String, req: TimeSyncRequest): Result<TimeSyncResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = json.encodeToString(req)
                val (code, resp) = postJson("http://$hostIp:$port/api/v1/sync/time", payload, token)
                if (code == 401) error("UNAUTHORIZED")
                if (code != 200) error("Gagal sinkron waktu (HTTP $code)")
                json.decodeFromString<TimeSyncResponse>(resp)
            }
        }

    private fun getRequest(urlStr: String, bearerToken: String?): Pair<Int, String> {
        val conn = openLocalConnection(urlStr).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 15_000
            if (bearerToken != null) setRequestProperty("Authorization", "Bearer $bearerToken")
        }
        return try {
            conn.responseCode to readResponseText(conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun postJson(urlStr: String, jsonBody: String, bearerToken: String?): Pair<Int, String> {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val conn = openLocalConnection(urlStr).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 20_000
            doOutput = true
            setFixedLengthStreamingMode(bytes.size)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (bearerToken != null) setRequestProperty("Authorization", "Bearer $bearerToken")
        }
        return try {
            conn.outputStream.use { it.write(bytes) }
            conn.responseCode to readResponseText(conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun readResponseText(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }
}
