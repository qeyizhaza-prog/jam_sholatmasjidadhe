package com.masjiddigital.tv.network

import com.masjiddigital.shared.*
import com.masjiddigital.tv.data.MasjidDatabaseHelper
import com.masjiddigital.tv.pairing.PairingSessionManager
import com.masjiddigital.tv.sync.SyncStagingManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.*
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Lightweight, memory-safe local HTTP/1.1 server for Android TV Receiver.
 * - Enforces LAN-only client IP check
 * - Enforces short-lived session Bearer tokens on sync endpoints
 * - Streams media uploads directly to staging without buffering in RAM
 * - Serves active media files with HTTP Range support for WebView MP4 playback
 */
class LocalHttpServer(
    private val port: Int = ProtocolConstants.DEFAULT_HTTP_PORT,
    private val dbHelper: MasjidDatabaseHelper,
    private val pairingManager: PairingSessionManager,
    private val stagingManager: SyncStagingManager,
    private val isBluetoothSupported: () -> Boolean,
    private val onSyncTime: (TimeSyncRequest) -> TimeSyncResponse,
    private val onSyncActivity: (String?) -> Unit
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        executor = Executors.newCachedThreadPool()
        executor?.execute {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress("0.0.0.0", port))
                }
                serverSocket = ss
                while (running) {
                    val client = ss.accept()
                    executor?.execute { handleClient(client) }
                }
            } catch (_: Exception) {
                running = false
            }
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        executor?.shutdownNow()
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 30_000
            val out = BufferedOutputStream(client.getOutputStream())
            val input = BufferedInputStream(client.getInputStream())

            // Security: LAN-only enforcement (PRD 7.5)
            if (!ValidationUtils.isLocalLanAddress(client.inetAddress)) {
                sendJson(out, 403, """{"error":"Akses hanya diizinkan dari jaringan lokal (LAN)."}""")
                return
            }

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0].uppercase(Locale.US)
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore('?')
            val query = parseQuery(fullTarget.substringAfter('?', ""))

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase(Locale.US)
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }

            try {
                when {
                    // Local media serving for WebView (supports HTTP Range for MP4)
                    method == "GET" && path.startsWith("/media/") -> {
                        val fileName = URLDecoder.decode(path.removePrefix("/media/"), "UTF-8")
                        serveMediaFile(out, fileName, headers["range"])
                    }

                    // Public LAN health check
                    method == "GET" && path == "/api/v1/health" -> {
                        val resp = DeviceHealthResponse(
                            deviceId = pairingManager.deviceId,
                            tvName = pairingManager.tvName,
                            protocolVersion = ProtocolConstants.PROTOCOL_VERSION,
                            storageFreeBytes = stagingManager.getFreeStorageBytes(),
                            storageTotalBytes = stagingManager.getTotalStorageBytes(),
                            bluetoothSupported = isBluetoothSupported(),
                            currentSyncVersion = dbHelper.getGlobalSyncVersion(),
                            serverTimeMs = System.currentTimeMillis()
                        )
                        sendJson(out, 200, json.encodeToString(resp))
                    }

                    // Pairing request (requires valid single-use QR pairing token)
                    method == "POST" && path == "/api/v1/pair/request" -> {
                        val body = readBodyString(input, headers["content-length"]?.toLongOrNull() ?: 0L)
                        val req = json.decodeFromString<PairRequestBody>(body)
                        val resp = pairingManager.handlePairRequest(req)
                        sendJson(out, if (resp.status == "EXPIRED") 400 else 200, json.encodeToString(resp))
                    }

                    // Pairing approval polling
                    method == "GET" && path == "/api/v1/pair/status" -> {
                        val sessionId = query["sessionId"].orEmpty()
                        val resp = pairingManager.getPairStatus(sessionId)
                        sendJson(out, 200, json.encodeToString(resp))
                    }

                    // Protected Sync Endpoints (require approved short-lived session Bearer token)
                    path.startsWith("/api/v1/sync/") -> {
                        if (!pairingManager.validateBearerToken(headers["authorization"])) {
                            sendJson(out, 401, """{"error":"Sesi tidak valid atau sudah kedaluwarsa. Lakukan pairing ulang."}""")
                            return
                        }
                        handleProtectedSync(method, path, headers, input, out)
                    }

                    else -> sendJson(out, 404, """{"error":"Endpoint tidak ditemukan."}""")
                }
            } catch (e: Exception) {
                sendJson(out, 500, """{"error":"Kesalahan server lokal: ${e.message?.replace("\"", "'")}"}""")
            }
        }
    }

    private fun handleProtectedSync(
        method: String,
        path: String,
        headers: Map<String, String>,
        input: BufferedInputStream,
        out: BufferedOutputStream
    ) {
        when {
            method == "GET" && path == "/api/v1/sync/manifest" -> {
                val resp = stagingManager.buildManifest(pairingManager.deviceId)
                sendJson(out, 200, json.encodeToString(resp))
            }

            method == "GET" && path == "/api/v1/sync/snapshot" -> {
                val resp = stagingManager.buildSnapshot()
                sendJson(out, 200, json.encodeToString(resp))
            }

            method == "GET" && path == "/api/v1/sync/logs" -> {
                val logs = dbHelper.getSyncLogs(50)
                sendJson(out, 200, json.encodeToString(logs))
            }

            method == "POST" && path == "/api/v1/sync/stage-data" -> {
                onSyncActivity("Menerima pembaruan data...")
                val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                val body = readBodyString(input, contentLength)
                val req = json.decodeFromString<SyncStageDataRequest>(body)
                val resp = stagingManager.stageData(req)
                if (!resp.ok) onSyncActivity(null)
                sendJson(out, if (resp.ok) 200 else 409, json.encodeToString(resp))
            }

            method == "POST" && path == "/api/v1/sync/stage-media" -> {
                val batchId = headers["x-sync-batch-id"].orEmpty()
                val mediaId = headers["x-media-id"].orEmpty()
                val fileName = headers["x-file-name"].orEmpty()
                val mimeType = headers["x-mime-type"] ?: "application/octet-stream"
                val sha256 = headers["x-sha256"].orEmpty()
                val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L

                onSyncActivity("Menerima media: $fileName")
                val resp = stagingManager.stageMediaStream(
                    syncBatchId = batchId,
                    mediaId = mediaId,
                    fileName = fileName,
                    mimeType = mimeType,
                    expectedSha256 = sha256,
                    contentLength = contentLength,
                    inputStream = input
                )
                sendJson(out, if (resp.ok) 200 else 400, json.encodeToString(resp))
            }

            method == "POST" && path == "/api/v1/sync/commit" -> {
                onSyncActivity("Menerapkan perubahan...")
                val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                val body = readBodyString(input, contentLength)
                val req = json.decodeFromString<SyncCommitRequest>(body)
                val resp = stagingManager.commitBatch(req.syncBatchId)
                onSyncActivity(null)
                sendJson(out, if (resp.ok) 200 else 400, json.encodeToString(resp))
            }

            method == "POST" && path == "/api/v1/sync/abort" -> {
                val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                val body = readBodyString(input, contentLength)
                val req = json.decodeFromString<SyncCommitRequest>(body)
                stagingManager.abortBatch(req.syncBatchId)
                onSyncActivity(null)
                sendJson(out, 200, """{"ok":true}""")
            }

            method == "POST" && path == "/api/v1/sync/time" -> {
                val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                val body = readBodyString(input, contentLength)
                val req = json.decodeFromString<TimeSyncRequest>(body)
                val resp = onSyncTime(req)
                sendJson(out, 200, json.encodeToString(resp))
            }

            else -> sendJson(out, 404, """{"error":"Endpoint sinkronisasi tidak ditemukan."}""")
        }
    }

    private fun serveMediaFile(out: BufferedOutputStream, fileName: String, rangeHeader: String?) {
        val file = stagingManager.getActiveMediaFile(fileName)
        if (file == null) {
            sendJson(out, 404, """{"error":"File media tidak ditemukan."}""")
            return
        }

        val fileLen = file.length()
        val mime = when (ValidationUtils.getExtension(file.name)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            else -> "application/octet-stream"
        }

        var start = 0L
        var end = fileLen - 1
        var isPartial = false

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val rangeSpec = rangeHeader.removePrefix("bytes=").substringBefore(',')
            val bounds = rangeSpec.split('-')
            start = bounds.getOrNull(0)?.toLongOrNull() ?: 0L
            end = bounds.getOrNull(1)?.toLongOrNull() ?: (fileLen - 1)
            if (start in 0 until fileLen && end >= start) {
                end = minOf(end, fileLen - 1)
                isPartial = true
            }
        }

        val lengthToSend = (end - start) + 1
        val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val headerBuilder = StringBuilder()
            .append(statusLine).append("\r\n")
            .append("Content-Type: ").append(mime).append("\r\n")
            .append("Content-Length: ").append(lengthToSend).append("\r\n")
            .append("Accept-Ranges: bytes\r\n")
            .append("Access-Control-Allow-Origin: *\r\n")
        if (isPartial) {
            headerBuilder.append("Content-Range: bytes ").append(start).append("-").append(end).append("/").append(fileLen).append("\r\n")
        }
        headerBuilder.append("Connection: close\r\n\r\n")
        out.write(headerBuilder.toString().toByteArray(Charsets.UTF_8))

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(16384)
            var remaining = lengthToSend
            while (remaining > 0) {
                val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (read == -1) break
                out.write(buf, 0, read)
                remaining -= read
            }
        }
        out.flush()
    }

    private fun sendJson(out: BufferedOutputStream, statusCode: Int, jsonBody: String) {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val statusText = when (statusCode) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            else -> "Internal Server Error"
        }
        val headers = "HTTP/1.1 $statusCode $statusText\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("UTF-8")
            if (b == '\n'.code) {
                val str = baos.toString("UTF-8")
                return if (prev == '\r'.code && str.endsWith("\r")) str.dropLast(1) else str
            }
            baos.write(b)
            prev = b
        }
    }

    private fun readBodyString(input: BufferedInputStream, contentLength: Long): String {
        if (contentLength <= 0L) return ""
        val maxJsonBytes = 10L * 1024 * 1024
        val toReadTotal = minOf(contentLength, maxJsonBytes).toInt()
        val buf = ByteArray(toReadTotal)
        var offset = 0
        while (offset < toReadTotal) {
            val read = input.read(buf, offset, toReadTotal - offset)
            if (read == -1) break
            offset += read
        }
        return String(buf, 0, offset, Charsets.UTF_8)
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
        }.toMap()
    }
}
