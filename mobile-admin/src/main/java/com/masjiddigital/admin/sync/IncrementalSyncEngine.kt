package com.masjiddigital.admin.sync

import android.os.Build
import com.masjiddigital.admin.data.AdminLocalStore
import com.masjiddigital.admin.network.BluetoothSyncClient
import com.masjiddigital.admin.network.TvApiClient
import com.masjiddigital.shared.*
import java.io.File
import java.util.UUID

sealed class SyncOutcome {
    data class Success(val response: SyncCommitResponse) : SyncOutcome()
    data class Conflict(val conflicts: List<ConflictItem>) : SyncOutcome()
    data class AuthExpired(val message: String) : SyncOutcome()
    data class Failure(val message: String) : SyncOutcome()
    data object NoChanges : SyncOutcome()
}

data class SyncProgress(
    val stageLabel: String,
    val fraction: Float
)

class IncrementalSyncEngine(
    private val store: AdminLocalStore,
    private val api: TvApiClient,
    private val btClient: BluetoothSyncClient
) {
    suspend fun pullSnapshotFromTv(): Result<SyncSnapshotResponse> {
        val session = store.getSession()
            ?: return Result.failure(IllegalStateException("Belum terhubung ke TV Box."))
        val res = if (session.connectionMethod == ConnectionMethod.BLUETOOTH && !session.bluetoothAddress.isNullOrBlank()) {
            btClient.getSnapshot(session.bluetoothAddress, session.sessionToken)
        } else {
            api.getSnapshot(session.hostIp, session.port, session.sessionToken)
        }
        res.onSuccess { snapshot ->
            store.applyTvSnapshot(snapshot)
        }
        return res
    }

    suspend fun syncTimeWithPhone(): Result<TimeSyncResponse> {
        val session = store.getSession()
            ?: return Result.failure(IllegalStateException("Belum terhubung ke TV Box."))
        if (!session.isTokenValid()) {
            return Result.failure(IllegalStateException("Sesi berakhir. Scan QR atau hubungkan Bluetooth ulang."))
        }
        val req = TimeSyncRequest(
            phoneTimeMs = System.currentTimeMillis(),
            timezone = java.util.TimeZone.getDefault().id
        )
        return if (session.connectionMethod == ConnectionMethod.BLUETOOTH && !session.bluetoothAddress.isNullOrBlank()) {
            btClient.syncTime(session.bluetoothAddress, session.sessionToken, req)
        } else {
            api.syncTime(session.hostIp, session.port, session.sessionToken, req)
        }
    }

    suspend fun runIncrementalSync(
        preferPhoneLatest: Boolean = false,
        onProgress: (SyncProgress) -> Unit
    ): SyncOutcome {
        val session = store.getSession()
            ?: return SyncOutcome.Failure("Belum ada TV Box yang terhubung. Scan QR terlebih dahulu.")

        if (!session.isTokenValid()) {
            return SyncOutcome.AuthExpired("Sesi koneksi sudah berakhir. Silakan scan QR di layar TV untuk sesi baru.")
        }

        val summary = store.getPendingChangeSummary()
        if (summary.totalChanges == 0 && !preferPhoneLatest) {
            return SyncOutcome.NoChanges
        }

        val startedAt = System.currentTimeMillis()
        val batchId = UUID.randomUUID().toString()
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
        val useBluetooth = session.connectionMethod == ConnectionMethod.BLUETOOTH && !session.bluetoothAddress.isNullOrBlank()
        val method = if (useBluetooth) ConnectionMethod.BLUETOOTH else api.detectActiveConnectionMethod()

        // Step 1: Fetch TV Manifest
        onProgress(SyncProgress(if (useBluetooth) "Memeriksa versi data TV via Bluetooth..." else "Memeriksa versi data TV Box...", 0.1f))
        val manifestResult = if (useBluetooth) {
            btClient.getManifest(session.bluetoothAddress!!, session.sessionToken)
        } else {
            api.getManifest(session.hostIp, session.port, session.sessionToken)
        }
        val manifest = manifestResult.getOrElse { err ->
            if (err.message == "UNAUTHORIZED") {
                store.clearSession()
                return SyncOutcome.AuthExpired("Sesi tidak valid di TV Box. Lakukan pairing QR ulang.")
            }
            return recordFailure(deviceName, method, startedAt, err.message ?: "Gagal menghubungi TV Box.")
        }

        // Lookup maps for TV current versions when admin explicitly chooses "Pakai Versi Update Terakhir HP"
        val tvScheduleVer = manifest.schedules.associate { it.id to it.version }
        val tvAnnVer = manifest.announcements.associate { it.id to it.version }
        val tvMediaVer = manifest.mediaAssets.associate { it.id to it.version }
        val tvPlVer = manifest.playlists.associate { it.id to it.version }

        // Step 2: Build minimal incremental diff payload (only changed/created/deleted items;
        // if preferPhoneLatest=true, aligns baseVersion with TV manifest so phone's latest edits win explicitly)
        val settingsTracked = store.getSettingsTracked()
        val settingsChange = if (settingsTracked.syncState == SyncState.UPDATED || preferPhoneLatest) {
            val baseVer = if (preferPhoneLatest) manifest.settingsVersion else settingsTracked.baseVersion
            EntityChangeEnvelope("UPDATE", "default", baseVer, settingsTracked.data)
        } else null

        val scheduleChanges = store.getSchedulesTracked(includeDeleted = true)
            .filter { it.syncState != SyncState.UNCHANGED || preferPhoneLatest }
            .map {
                val baseVer = if (preferPhoneLatest) (tvScheduleVer[it.data.id] ?: 0L) else it.baseVersion
                val op = if (preferPhoneLatest && it.syncState == SyncState.UNCHANGED) {
                    if (tvScheduleVer.containsKey(it.data.id)) "UPDATE" else "CREATE"
                } else mapOperation(it.syncState)
                EntityChangeEnvelope(
                    operation = op,
                    id = it.data.id,
                    baseVersion = baseVer,
                    payload = if (it.syncState == SyncState.DELETED) null else it.data
                )
            }

        val announcementChanges = store.getAnnouncementsTracked(includeDeleted = true)
            .filter { it.syncState != SyncState.UNCHANGED || preferPhoneLatest }
            .map {
                val baseVer = if (preferPhoneLatest) (tvAnnVer[it.data.id] ?: 0L) else it.baseVersion
                val op = if (preferPhoneLatest && it.syncState == SyncState.UNCHANGED) {
                    if (tvAnnVer.containsKey(it.data.id)) "UPDATE" else "CREATE"
                } else mapOperation(it.syncState)
                EntityChangeEnvelope(
                    operation = op,
                    id = it.data.id,
                    baseVersion = baseVer,
                    payload = if (it.syncState == SyncState.DELETED) null else it.data
                )
            }

        val trackedMediaAll = store.getMediaTracked(includeDeleted = true)
        val mediaChanges = trackedMediaAll
            .filter { it.syncState != SyncState.UNCHANGED }
            .map {
                val baseVer = if (preferPhoneLatest) (tvMediaVer[it.data.id] ?: 0L) else it.baseVersion
                EntityChangeEnvelope(
                    operation = mapOperation(it.syncState),
                    id = it.data.id,
                    baseVersion = baseVer,
                    payload = if (it.syncState == SyncState.DELETED) null else it.data
                )
            }

        val playlistChanges = store.getPlaylistsTracked(includeDeleted = true)
            .filter { it.syncState != SyncState.UNCHANGED }
            .map {
                val baseVer = if (preferPhoneLatest) (tvPlVer[it.data.id] ?: 0L) else it.baseVersion
                EntityChangeEnvelope(
                    operation = mapOperation(it.syncState),
                    id = it.data.id,
                    baseVersion = baseVer,
                    payload = if (it.syncState == SyncState.DELETED) null else it.data
                )
            }

        // Step 3: Stage structured data
        onProgress(SyncProgress("Mengirim perubahan data...", 0.25f))
        val stageReq = SyncStageDataRequest(
            syncBatchId = batchId,
            adminDeviceId = store.adminDeviceId,
            adminDeviceName = deviceName,
            connectionMethod = method,
            settingsChange = settingsChange,
            scheduleChanges = scheduleChanges,
            announcementChanges = announcementChanges,
            mediaChanges = mediaChanges,
            playlistChanges = playlistChanges
        )

        val stageResp = if (useBluetooth) {
            btClient.stageData(session.bluetoothAddress!!, session.sessionToken, stageReq)
        } else {
            api.stageData(session.hostIp, session.port, session.sessionToken, stageReq)
        }.getOrElse { err ->
            if (err.message == "UNAUTHORIZED") {
                store.clearSession()
                return SyncOutcome.AuthExpired("Sesi kedaluwarsa saat mengirim data.")
            }
            return recordFailure(deviceName, method, startedAt, err.message ?: "Gagal mengirim data.")
        }

        if (!stageResp.ok) {
            if (stageResp.conflicts.isNotEmpty()) {
                store.recordSyncHistory(
                    SyncLogDto(
                        timestamp = System.currentTimeMillis(),
                        adminDeviceName = deviceName,
                        connectionMethod = method,
                        createdCount = 0,
                        updatedCount = 0,
                        deletedCount = 0,
                        status = "CONFLICT",
                        durationMs = System.currentTimeMillis() - startedAt,
                        errorMessage = stageResp.conflicts.joinToString("; ") { it.reason }
                    )
                )
                return SyncOutcome.Conflict(stageResp.conflicts)
            }
            return recordFailure(deviceName, method, startedAt, stageResp.errors.joinToString("; "))
        }

        // Step 4: Upload only required changed media files directly (no ZIP!)
        val mediaById = trackedMediaAll.associateBy { it.data.id }
        val requiredIds = stageResp.requiredMediaIds
        if (requiredIds.isNotEmpty() && useBluetooth) {
            return recordFailure(
                deviceName,
                method,
                startedAt,
                "Transfer file media foto/video baru lebih disarankan via Wi-Fi / Hotspot. Data teks/jadwal tetap bisa disinkronkan via Bluetooth."
            )
        }
        if (requiredIds.isNotEmpty()) {
            val totalUploadBytes = requiredIds.sumOf { mediaById[it]?.data?.sizeBytes ?: 0L }
            if (manifest.storageFreeBytes < totalUploadBytes + 32L * 1024 * 1024) {
                api.abortBatch(session.hostIp, session.port, session.sessionToken, batchId)
                return recordFailure(deviceName, method, startedAt, "Penyimpanan TV Box hampir penuh. Hapus media lama terlebih dahulu.")
            }

            for ((idx, mediaId) in requiredIds.withIndex()) {
                val tracked = mediaById[mediaId]
                val file = tracked?.localFilePath?.let { File(it) }
                if (tracked == null || file == null || !file.exists()) {
                    api.abortBatch(session.hostIp, session.port, session.sessionToken, batchId)
                    return recordFailure(deviceName, method, startedAt, "File lokal untuk media $mediaId tidak ditemukan.")
                }

                val uploadResp = api.stageMediaFile(
                    hostIp = session.hostIp,
                    port = session.port,
                    token = session.sessionToken,
                    batchId = batchId,
                    media = tracked.data,
                    file = file,
                    onBytesSent = { sent, total ->
                        val fileFrac = if (total > 0) sent.toFloat() / total.toFloat() else 1f
                        val overall = 0.30f + ((idx + fileFrac) / requiredIds.size.toFloat()) * 0.55f
                        onProgress(SyncProgress("Mengunggah ${tracked.data.originalName} (${(fileFrac * 100).toInt()}%)", overall))
                    }
                ).getOrElse { err ->
                    api.abortBatch(session.hostIp, session.port, session.sessionToken, batchId)
                    return recordFailure(deviceName, method, startedAt, "Gagal mengunggah ${tracked.data.originalName}: ${err.message}")
                }

                if (!uploadResp.ok) {
                    api.abortBatch(session.hostIp, session.port, session.sessionToken, batchId)
                    return recordFailure(deviceName, method, startedAt, uploadResp.error ?: "Validasi media gagal di TV Box.")
                }
            }
        }

        // Step 5: Atomic Commit on TV Box
        onProgress(SyncProgress("Menerapkan perubahan secara aman di TV...", 0.90f))
        val commitResp = if (useBluetooth) {
            btClient.commitBatch(session.bluetoothAddress!!, session.sessionToken, batchId)
        } else {
            api.commitBatch(session.hostIp, session.port, session.sessionToken, batchId)
        }.getOrElse { err ->
            return recordFailure(deviceName, method, startedAt, "Gagal commit di TV Box: ${err.message}")
        }

        if (!commitResp.ok) {
            return recordFailure(deviceName, method, startedAt, commitResp.errors.joinToString("; "))
        }

        // Step 6: Auto-align TV app clock with Phone Admin clock & refresh local snapshot
        onProgress(SyncProgress("Menyelaraskan jam aplikasi & versi sinkronisasi...", 0.96f))
        syncTimeWithPhone()
        val snapRes = if (useBluetooth) {
            btClient.getSnapshot(session.bluetoothAddress!!, session.sessionToken)
        } else {
            api.getSnapshot(session.hostIp, session.port, session.sessionToken)
        }
        snapRes.onSuccess { snap ->
            store.applyTvSnapshot(snap)
        }

        store.recordSyncHistory(
            SyncLogDto(
                timestamp = System.currentTimeMillis(),
                adminDeviceName = deviceName,
                connectionMethod = method,
                createdCount = commitResp.createdCount,
                updatedCount = commitResp.updatedCount,
                deletedCount = commitResp.deletedCount,
                status = "SUCCESS",
                durationMs = System.currentTimeMillis() - startedAt
            )
        )

        onProgress(SyncProgress("Sinkronisasi selesai!", 1.0f))
        return SyncOutcome.Success(commitResp)
    }

    private fun mapOperation(syncState: String): String = when (syncState) {
        SyncState.CREATED -> "CREATE"
        SyncState.UPDATED -> "UPDATE"
        SyncState.DELETED -> "DELETE"
        else -> "UPDATE"
    }

    private fun recordFailure(deviceName: String, method: String, startedAt: Long, errorMsg: String): SyncOutcome.Failure {
        store.recordSyncHistory(
            SyncLogDto(
                timestamp = System.currentTimeMillis(),
                adminDeviceName = deviceName,
                connectionMethod = method,
                createdCount = 0,
                updatedCount = 0,
                deletedCount = 0,
                status = "FAILED",
                durationMs = System.currentTimeMillis() - startedAt,
                errorMessage = errorMsg
            )
        )
        return SyncOutcome.Failure(errorMsg)
    }
}
