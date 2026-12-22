package com.masjiddigital.admin.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.masjiddigital.shared.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID

data class PairedBtDevice(
    val name: String,
    val address: String
)

class BluetoothSyncClient(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun hasPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<PairedBtDevice> {
        if (!hasPermission()) return emptyList()
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return emptyList()
        val adapter = mgr.adapter ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return adapter.bondedDevices
            .map { PairedBtDevice(name = it.name ?: it.address, address = it.address) }
            .sortedByDescending {
                val n = it.name.lowercase()
                n.contains("jam sholat") || n.contains("masjid") || n.contains("tv")
            }
    }

    @SuppressLint("MissingPermission")
    suspend fun sendRpc(btAddress: String, request: BluetoothRpcRequest): Result<BluetoothRpcResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasPermission()) error("Izin Bluetooth belum diberikan.")
                val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                    ?: error("Bluetooth tidak tersedia di HP ini.")
                val adapter = mgr.adapter ?: error("Adapter Bluetooth tidak ditemukan.")
                if (!adapter.isEnabled) error("Bluetooth HP sedang nonaktif. Aktifkan Bluetooth terlebih dahulu.")

                try { adapter.cancelDiscovery() } catch (_: Exception) {}
                val device = adapter.getRemoteDevice(btAddress)
                val uuid = UUID.fromString(ProtocolConstants.BLUETOOTH_SPP_UUID)
                val socket = try {
                    device.createInsecureRfcommSocketToServiceRecord(uuid).also { it.connect() }
                } catch (_: Exception) {
                    device.createRfcommSocketToServiceRecord(uuid).also { it.connect() }
                }
                socket.use { s ->
                    val writer = BufferedWriter(OutputStreamWriter(s.outputStream, Charsets.UTF_8))
                    val reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                    writer.write(json.encodeToString(request))
                    writer.newLine()
                    writer.flush()
                    val respLine = reader.readLine() ?: error("Tidak ada respons dari TV Box via Bluetooth.")
                    json.decodeFromString<BluetoothRpcResponse>(respLine)
                }
            }
        }

    suspend fun requestPairing(btAddress: String, body: PairRequestBody): Result<PairRequestResponse> =
        sendRpc(btAddress, BluetoothRpcRequest("pair_request", payloadJson = json.encodeToString(body))).mapCatching {
            if (it.statusCode !in 200..299) error("Gagal pairing Bluetooth: ${it.bodyJson}")
            json.decodeFromString<PairRequestResponse>(it.bodyJson)
        }

    suspend fun pollPairStatus(btAddress: String, sessionId: String): Result<PairStatusResponse> =
        sendRpc(btAddress, BluetoothRpcRequest("pair_status", sessionId = sessionId)).mapCatching {
            json.decodeFromString<PairStatusResponse>(it.bodyJson)
        }

    suspend fun getManifest(btAddress: String, token: String): Result<SyncManifestResponse> =
        sendRpc(btAddress, BluetoothRpcRequest("manifest", bearerToken = token)).mapCatching {
            if (it.statusCode == 401) error("UNAUTHORIZED")
            if (it.statusCode != 200) error("Gagal membaca manifest BT (${it.statusCode})")
            json.decodeFromString<SyncManifestResponse>(it.bodyJson)
        }

    suspend fun getSnapshot(btAddress: String, token: String): Result<SyncSnapshotResponse> =
        sendRpc(btAddress, BluetoothRpcRequest("snapshot", bearerToken = token)).mapCatching {
            if (it.statusCode == 401) error("UNAUTHORIZED")
            if (it.statusCode != 200) error("Gagal memuat data TV via BT (${it.statusCode})")
            json.decodeFromString<SyncSnapshotResponse>(it.bodyJson)
        }

    suspend fun stageData(btAddress: String, token: String, req: SyncStageDataRequest): Result<SyncStageResponse> =
        sendRpc(btAddress, BluetoothRpcRequest("stage_data", bearerToken = token, payloadJson = json.encodeToString(req))).mapCatching {
            if (it.statusCode == 401) error("UNAUTHORIZED")
            json.decodeFromString<SyncStageResponse>(it.bodyJson)
        }

    suspend fun commitBatch(btAddress: String, token: String, batchId: String): Result<SyncCommitResponse> =
        sendRpc(btAddress, BluetoothRpcRequest("commit", bearerToken = token, payloadJson = json.encodeToString(SyncCommitRequest(batchId)))).mapCatching {
            if (it.statusCode == 401) error("UNAUTHORIZED")
            json.decodeFromString<SyncCommitResponse>(it.bodyJson)
        }

    suspend fun syncTime(btAddress: String, token: String, req: TimeSyncRequest): Result<TimeSyncResponse> =
        sendRpc(btAddress, BluetoothRpcRequest("sync_time", bearerToken = token, payloadJson = json.encodeToString(req))).mapCatching {
            if (it.statusCode == 401) error("UNAUTHORIZED")
            json.decodeFromString<TimeSyncResponse>(it.bodyJson)
        }
}
