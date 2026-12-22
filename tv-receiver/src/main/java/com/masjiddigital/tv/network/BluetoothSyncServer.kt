package com.masjiddigital.tv.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.masjiddigital.shared.*
import com.masjiddigital.tv.data.MasjidDatabaseHelper
import com.masjiddigital.tv.pairing.PairingSessionManager
import com.masjiddigital.tv.sync.SyncStagingManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Bluetooth Classic RFCOMM server for Android TV Receiver.
 * Allows Mobile Admin to select the TV's Bluetooth name ("Jam Sholat ...")
 * and perform pairing + incremental data sync without Wi-Fi.
 */
class BluetoothSyncServer(
    private val context: Context,
    private val dbHelper: MasjidDatabaseHelper,
    private val pairingManager: PairingSessionManager,
    private val stagingManager: SyncStagingManager,
    private val onSyncTime: (TimeSyncRequest) -> TimeSyncResponse,
    private val onSyncActivity: (String?) -> Unit
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var serverSocket: BluetoothServerSocket? = null
    private var executor: ExecutorService? = null
    @Volatile private var running = false

    fun isSupported(): Boolean {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) return false
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        val adapter = mgr.adapter ?: return false
        return adapter.isEnabled
    }

    @SuppressLint("MissingPermission")
    fun getBluetoothName(): String {
        return try {
            if (!hasConnectPermission()) return "Jam Sholat TV (Izin BT diperlukan)"
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            mgr?.adapter?.name ?: "Jam Sholat TV"
        } catch (_: Exception) {
            "Jam Sholat TV"
        }
    }

    @SuppressLint("MissingPermission")
    fun setFriendlyName(name: String): Boolean {
        return try {
            if (!hasConnectPermission()) return false
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = mgr?.adapter ?: return false
            adapter.name = name.take(30)
            true
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun getAdapterAddressOrNull(): String? {
        return try {
            if (!isSupported() || !hasConnectPermission()) return null
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            mgr?.adapter?.address
        } catch (_: Exception) {
            null
        }
    }

    private fun hasConnectPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    @SuppressLint("MissingPermission")
    fun startIfAvailable(): Boolean {
        if (running || !isSupported() || !hasConnectPermission()) return false
        return try {
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            val adapter: BluetoothAdapter = mgr.adapter ?: return false
            val uuid = UUID.fromString(ProtocolConstants.BLUETOOTH_SPP_UUID)
            serverSocket = try {
                adapter.listenUsingInsecureRfcommWithServiceRecord("JamSholatMasjidDigital", uuid)
            } catch (_: Exception) {
                adapter.listenUsingRfcommWithServiceRecord("JamSholatMasjidDigital", uuid)
            }
            running = true
            executor = Executors.newCachedThreadPool()
            executor?.execute { acceptLoop() }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun acceptLoop() {
        while (running) {
            try {
                val client = serverSocket?.accept() ?: break
                executor?.execute { handleBluetoothClient(client) }
            } catch (_: Exception) {
                if (!running) break
            }
        }
    }

    private fun handleBluetoothClient(socket: BluetoothSocket) {
        socket.use { client ->
            try {
                val reader = BufferedReader(InputStreamReader(client.inputStream, Charsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(client.outputStream, Charsets.UTF_8))
                val line = reader.readLine() ?: return
                val rpcReq = json.decodeFromString<BluetoothRpcRequest>(line)
                val rpcResp = dispatchRpc(rpcReq)
                writer.write(json.encodeToString(rpcResp))
                writer.newLine()
                writer.flush()
            } catch (_: Exception) {
            }
        }
    }

    private fun dispatchRpc(req: BluetoothRpcRequest): BluetoothRpcResponse {
        return try {
            when (req.action) {
                "health" -> {
                    val resp = DeviceHealthResponse(
                        deviceId = pairingManager.deviceId,
                        tvName = pairingManager.tvName,
                        protocolVersion = ProtocolConstants.PROTOCOL_VERSION,
                        storageFreeBytes = stagingManager.getFreeStorageBytes(),
                        storageTotalBytes = stagingManager.getTotalStorageBytes(),
                        bluetoothSupported = true,
                        currentSyncVersion = dbHelper.getGlobalSyncVersion(),
                        serverTimeMs = System.currentTimeMillis()
                    )
                    BluetoothRpcResponse(200, json.encodeToString(resp))
                }

                "pair_request" -> {
                    val body = json.decodeFromString<PairRequestBody>(req.payloadJson.orEmpty())
                    val resp = pairingManager.handleBluetoothPairRequest(body)
                    BluetoothRpcResponse(200, json.encodeToString(resp))
                }

                "pair_status" -> {
                    val resp = pairingManager.getPairStatus(req.sessionId.orEmpty())
                    BluetoothRpcResponse(200, json.encodeToString(resp))
                }

                "manifest", "snapshot", "stage_data", "commit", "abort", "sync_time" -> {
                    if (!pairingManager.validateBearerToken("Bearer ${req.bearerToken.orEmpty()}")) {
                        return BluetoothRpcResponse(401, """{"error":"Sesi Bluetooth tidak valid atau kedaluwarsa."}""")
                    }
                    when (req.action) {
                        "manifest" -> BluetoothRpcResponse(200, json.encodeToString(stagingManager.buildManifest(pairingManager.deviceId)))
                        "snapshot" -> BluetoothRpcResponse(200, json.encodeToString(stagingManager.buildSnapshot()))
                        "sync_time" -> {
                            val timeReq = json.decodeFromString<TimeSyncRequest>(req.payloadJson.orEmpty())
                            val resp = onSyncTime(timeReq)
                            BluetoothRpcResponse(200, json.encodeToString(resp))
                        }
                        "stage_data" -> {
                            onSyncActivity("Menerima data via Bluetooth...")
                            val stageReq = json.decodeFromString<SyncStageDataRequest>(req.payloadJson.orEmpty())
                            val resp = stagingManager.stageData(stageReq)
                            if (!resp.ok) onSyncActivity(null)
                            BluetoothRpcResponse(if (resp.ok) 200 else 409, json.encodeToString(resp))
                        }
                        "commit" -> {
                            onSyncActivity("Menerapkan perubahan Bluetooth...")
                            val commitReq = json.decodeFromString<SyncCommitRequest>(req.payloadJson.orEmpty())
                            val resp = stagingManager.commitBatch(commitReq.syncBatchId)
                            onSyncActivity(null)
                            BluetoothRpcResponse(if (resp.ok) 200 else 400, json.encodeToString(resp))
                        }
                        "abort" -> {
                            val abortReq = json.decodeFromString<SyncCommitRequest>(req.payloadJson.orEmpty())
                            stagingManager.abortBatch(abortReq.syncBatchId)
                            onSyncActivity(null)
                            BluetoothRpcResponse(200, """{"ok":true}""")
                        }
                        else -> BluetoothRpcResponse(404, """{"error":"Aksi tidak dikenal."}""")
                    }
                }

                else -> BluetoothRpcResponse(404, """{"error":"Aksi Bluetooth tidak ditemukan."}""")
            }
        } catch (e: Exception) {
            onSyncActivity(null)
            BluetoothRpcResponse(500, """{"error":"Kesalahan Bluetooth TV: ${e.message?.replace("\"", "'")}"}""")
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        executor?.shutdownNow()
        executor = null
    }
}
