package com.masjiddigital.tv.sync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.StatFs
import com.masjiddigital.shared.*
import com.masjiddigital.tv.data.MasjidDatabaseHelper
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

class SyncStagingManager(
    private val context: Context,
    private val dbHelper: MasjidDatabaseHelper,
    private val onCommitSuccess: () -> Unit
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    val activeMediaDir: File = File(context.filesDir, "media/active").apply { mkdirs() }
    val stagingRootDir: File = File(context.filesDir, "media/staging").apply { mkdirs() }
    val trashMediaDir: File = File(context.filesDir, "media/trash").apply { mkdirs() }
    val backupDir: File = File(context.filesDir, "backups").apply { mkdirs() }

    private data class StagedBatch(
        val request: SyncStageDataRequest,
        val startedAtMs: Long,
        val requiredMediaIds: Set<String>,
        val stagedFiles: ConcurrentHashMap<String, File> = ConcurrentHashMap()
    )

    private val batches = ConcurrentHashMap<String, StagedBatch>()

    fun getFreeStorageBytes(): Long {
        val stat = StatFs(context.filesDir.absolutePath)
        return stat.availableBytes
    }

    fun getTotalStorageBytes(): Long {
        val stat = StatFs(context.filesDir.absolutePath)
        return stat.totalBytes
    }

    fun getActiveMediaFile(fileName: String): File? {
        if (!ValidationUtils.isSafeFileName(fileName)) return null
        val file = File(activeMediaDir, fileName)
        if (!file.canonicalPath.startsWith(activeMediaDir.canonicalPath)) return null
        return if (file.exists() && file.isFile) file else null
    }

    fun buildManifest(tvDeviceId: String): SyncManifestResponse {
        val settings = dbHelper.getSettings()
        return SyncManifestResponse(
            tvDeviceId = tvDeviceId,
            globalSyncVersion = dbHelper.getGlobalSyncVersion(),
            storageFreeBytes = getFreeStorageBytes(),
            settingsVersion = settings.version,
            schedules = dbHelper.getAllSchedules(includeDeleted = true).map {
                SyncItemMeta(it.id, it.version, it.updatedAt, deleted = it.deletedAt != null)
            },
            announcements = dbHelper.getAllAnnouncements(includeDeleted = true).map {
                SyncItemMeta(it.id, it.version, it.updatedAt, deleted = it.deletedAt != null)
            },
            mediaAssets = dbHelper.getAllMediaAssets(includeDeleted = true).map {
                SyncItemMeta(it.id, it.version, it.updatedAt, sha256 = it.sha256, deleted = it.deletedAt != null)
            },
            playlists = dbHelper.getAllPlaylists(includeDeleted = true).map {
                SyncItemMeta(it.id, it.version, it.updatedAt, deleted = it.deletedAt != null)
            }
        )
    }

    fun buildSnapshot(): SyncSnapshotResponse = SyncSnapshotResponse(
        globalSyncVersion = dbHelper.getGlobalSyncVersion(),
        settings = dbHelper.getSettings(),
        schedules = dbHelper.getAllSchedules(includeDeleted = false),
        announcements = dbHelper.getAllAnnouncements(includeDeleted = false),
        mediaAssets = dbHelper.getAllMediaAssets(includeDeleted = false),
        playlists = dbHelper.getAllPlaylists(includeDeleted = false)
    )

    fun stageData(request: SyncStageDataRequest): SyncStageResponse {
        val conflicts = mutableListOf<ConflictItem>()
        val errors = mutableListOf<String>()

        // 1. Validate settings conflict
        request.settingsChange?.let { env ->
            val current = dbHelper.getSettings()
            if (env.baseVersion != current.version) {
                conflicts.add(
                    ConflictItem(
                        ProtocolConstants.ENTITY_SETTINGS, "default",
                        env.baseVersion, current.version,
                        "Pengaturan masjid di TV sudah berubah."
                    )
                )
            }
        }

        // 2. Validate schedules
        val existingSchedules = dbHelper.getAllSchedules(includeDeleted = true).associateBy { it.id }
        for (env in request.scheduleChanges) {
            val server = existingSchedules[env.id]
            if (env.operation != "CREATE" && server != null && env.baseVersion != server.version) {
                conflicts.add(ConflictItem(ProtocolConstants.ENTITY_PRAYER_SCHEDULES, env.id, env.baseVersion, server.version, "Jadwal tanggal ${env.id} konflik versi."))
            }
            if (env.operation != "DELETE") {
                val payload = env.payload
                if (payload == null) {
                    errors.add("Payload jadwal ${env.id} kosong.")
                } else {
                    errors.addAll(ValidationUtils.validatePrayerSchedule(payload))
                }
            }
        }

        // 3. Validate announcements
        val existingAnn = dbHelper.getAllAnnouncements(includeDeleted = true).associateBy { it.id }
        for (env in request.announcementChanges) {
            val server = existingAnn[env.id]
            if (env.operation != "CREATE" && server != null && env.baseVersion != server.version) {
                conflicts.add(ConflictItem(ProtocolConstants.ENTITY_ANNOUNCEMENTS, env.id, env.baseVersion, server.version, "Pengumuman ${env.id} konflik versi."))
            }
        }

        // 4. Validate media metadata & reference integrity on DELETE
        val existingMedia = dbHelper.getAllMediaAssets(includeDeleted = true).associateBy { it.id }
        val activePlaylistsAfterBatch = dbHelper.getAllPlaylists(includeDeleted = false).associateBy { it.id }.toMutableMap()
        for (pEnv in request.playlistChanges) {
            val plPayload = pEnv.payload
            if (pEnv.operation == "DELETE") {
                activePlaylistsAfterBatch.remove(pEnv.id)
            } else if (plPayload != null) {
                activePlaylistsAfterBatch[pEnv.id] = plPayload
            }
        }

        val requiredMediaIds = mutableSetOf<String>()
        for (env in request.mediaChanges) {
            val server = existingMedia[env.id]
            if (env.operation != "CREATE" && server != null && env.baseVersion != server.version) {
                conflicts.add(ConflictItem(ProtocolConstants.ENTITY_MEDIA_ASSETS, env.id, env.baseVersion, server.version, "Media ${env.id} konflik versi."))
            }
            if (env.operation == "DELETE") {
                val stillReferenced = activePlaylistsAfterBatch.values.any { it.mediaId == env.id && it.isActive }
                if (stillReferenced) {
                    errors.add("Media ${env.id} masih digunakan di playlist aktif. Hapus dari playlist terlebih dahulu.")
                }
            } else {
                val payload = env.payload
                if (payload == null) {
                    errors.add("Payload media ${env.id} kosong.")
                } else {
                    val (allowed, reason) = ValidationUtils.isAllowedMedia(payload.fileName, payload.mimeType, payload.sizeBytes)
                    if (!allowed) {
                        errors.add(reason ?: "Media tidak valid.")
                    } else {
                        // Only require binary upload if file isn't already active with identical SHA-256
                        val alreadyActive = server != null &&
                            server.deletedAt == null &&
                            server.sha256.equals(payload.sha256, ignoreCase = true) &&
                            getActiveMediaFile(server.fileName) != null
                        if (!alreadyActive) {
                            requiredMediaIds.add(payload.id)
                        }
                    }
                }
            }
        }

        // 5. Validate playlist conflicts
        val existingPlaylists = dbHelper.getAllPlaylists(includeDeleted = true).associateBy { it.id }
        for (env in request.playlistChanges) {
            val server = existingPlaylists[env.id]
            if (env.operation != "CREATE" && server != null && env.baseVersion != server.version) {
                conflicts.add(ConflictItem(ProtocolConstants.ENTITY_PLAYLISTS, env.id, env.baseVersion, server.version, "Playlist ${env.id} konflik versi."))
            }
        }

        if (conflicts.isNotEmpty() || errors.isNotEmpty()) {
            dbHelper.insertSyncLog(
                SyncLogDto(
                    timestamp = System.currentTimeMillis(),
                    adminDeviceName = request.adminDeviceName,
                    connectionMethod = request.connectionMethod,
                    createdCount = 0,
                    updatedCount = 0,
                    deletedCount = 0,
                    status = if (conflicts.isNotEmpty()) "CONFLICT" else "FAILED",
                    durationMs = 0,
                    errorMessage = (errors + conflicts.map { it.reason }).joinToString("; ")
                )
            )
            return SyncStageResponse(
                ok = false,
                syncBatchId = request.syncBatchId,
                conflicts = conflicts,
                errors = errors
            )
        }

        // Prepare staging directory for this batch
        val batchDir = File(stagingRootDir, request.syncBatchId)
        batchDir.deleteRecursively()
        batchDir.mkdirs()

        batches[request.syncBatchId] = StagedBatch(
            request = request,
            startedAtMs = System.currentTimeMillis(),
            requiredMediaIds = requiredMediaIds
        )

        return SyncStageResponse(
            ok = true,
            syncBatchId = request.syncBatchId,
            requiredMediaIds = requiredMediaIds.toList()
        )
    }

    fun stageMediaStream(
        syncBatchId: String,
        mediaId: String,
        fileName: String,
        mimeType: String,
        expectedSha256: String,
        contentLength: Long,
        inputStream: InputStream
    ): MediaStageResponse {
        val batch = batches[syncBatchId]
            ?: return MediaStageResponse(false, mediaId, false, 0, "Batch sinkronisasi tidak ditemukan.")

        val (allowed, reason) = ValidationUtils.isAllowedMedia(fileName, mimeType, contentLength)
        if (!allowed) {
            return MediaStageResponse(false, mediaId, false, 0, reason)
        }

        if (getFreeStorageBytes() < contentLength + 32L * 1024 * 1024) {
            return MediaStageResponse(false, mediaId, false, 0, "Ruang penyimpanan TV Box tidak mencukupi.")
        }

        val batchDir = File(stagingRootDir, syncBatchId).apply { mkdirs() }
        val tempFile = File(batchDir, "$mediaId.tmp")

        return try {
            var totalWritten = 0L
            FileOutputStream(tempFile).use { out ->
                val buf = ByteArray(16384)
                var remaining = contentLength
                while (remaining > 0) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = inputStream.read(buf, 0, toRead)
                    if (read == -1) break
                    out.write(buf, 0, read)
                    totalWritten += read
                    remaining -= read
                }
                out.flush()
            }

            if (totalWritten != contentLength) {
                tempFile.delete()
                return MediaStageResponse(false, mediaId, false, totalWritten, "Transfer terputus: ukuran diterima ($totalWritten) tidak sesuai ($contentLength).")
            }

            val actualSha = FileInputStream(tempFile).use { ValidationUtils.sha256(it) }
            if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
                tempFile.delete()
                return MediaStageResponse(false, mediaId, false, totalWritten, "Checksum SHA-256 tidak cocok.")
            }

            // Verify media can be decoded on this TV Box
            val decodeOk = verifyMediaDecodable(tempFile, mimeType)
            if (!decodeOk) {
                tempFile.delete()
                return MediaStageResponse(false, mediaId, true, totalWritten, "File media korup atau codec tidak didukung oleh TV Box.")
            }

            batch.stagedFiles[mediaId] = tempFile
            MediaStageResponse(true, mediaId, true, totalWritten)
        } catch (e: Exception) {
            tempFile.delete()
            MediaStageResponse(false, mediaId, false, 0, "Gagal menyimpan file staging: ${e.message}")
        }
    }

    private fun verifyMediaDecodable(file: File, mimeType: String): Boolean {
        return try {
            if (mimeType.startsWith("image/")) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                opts.outWidth > 0 && opts.outHeight > 0
            } else if (mimeType == "video/mp4") {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    (duration?.toLongOrNull() ?: 0L) > 0L
                } finally {
                    retriever.release()
                }
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun commitBatch(syncBatchId: String): SyncCommitResponse {
        val batch = batches[syncBatchId]
            ?: return SyncCommitResponse(ok = false, errors = listOf("Batch sinkronisasi tidak ditemukan atau sudah kedaluwarsa."))

        val missingMedia = batch.requiredMediaIds.filter { !batch.stagedFiles.containsKey(it) }
        if (missingMedia.isNotEmpty()) {
            return SyncCommitResponse(
                ok = false,
                errors = listOf("File media belum lengkap di staging: ${missingMedia.joinToString()}")
            )
        }

        val req = batch.request
        val now = System.currentTimeMillis()
        var createdCount = 0
        var updatedCount = 0
        var deletedCount = 0

        val promotedFiles = mutableListOf<File>()
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            // 1. Apply mosque_settings
            req.settingsChange?.payload?.let { s ->
                val newVer = dbHelper.getSettings().version + 1
                db.insertWithOnConflict("mosque_settings", null, ContentValues().apply {
                    put("id", "default")
                    put("mosque_name", s.mosqueName)
                    put("mosque_address", s.mosqueAddress)
                    put("timezone", s.timezone)
                    put("latitude", s.latitude)
                    put("longitude", s.longitude)
                    put("logo_file_name", s.logoFileName)
                    put("gregorian_offset_days", s.gregorianOffsetDays)
                    put("hijri_offset_days", s.hijriOffsetDays)
                    put("clock_correction_minutes", s.clockCorrectionMinutes)
                    put("show_seconds", if (s.showSeconds) 1 else 0)
                    put("muadzin_mode", if (s.muadzinMode) 1 else 0)
                    put("audio_muted", if (s.audioMuted) 1 else 0)
                    put("default_slide_duration_sec", s.defaultSlideDurationSec)
                    put("poster_interval_minutes", s.posterIntervalMinutes)
                    put("slide_transition_style", s.slideTransitionStyle)
                    put("ticker_speed_px_per_sec", s.tickerSpeedPxPerSec)
                    put("iqomah_enabled", if (s.iqomahEnabled) 1 else 0)
                    put("iqomah_minutes", s.iqomahMinutes)
                    put("prayer_break_enabled", if (s.prayerBreakEnabled) 1 else 0)
                    put("prayer_break_minutes", s.prayerBreakMinutes)
                    put("power_save_enabled", if (s.powerSaveEnabled) 1 else 0)
                    put("power_save_start_time", s.powerSaveStartTime)
                    put("power_save_duration_hours", s.powerSaveDurationHours)
                    put("jumat_mode_enabled", if (s.jumatModeEnabled) 1 else 0)
                    put("jumat_khutbah_minutes", s.jumatKhutbahMinutes)
                    put("jumat_khatib_name", s.jumatKhatibName)
                    put("fadhilah_enabled", if (s.fadhilahEnabled) 1 else 0)
                    put("fadhilah_lead_minutes", s.fadhilahLeadMinutes)
                    put("tarhim_enabled", if (s.tarhimEnabled) 1 else 0)
                    put("tarhim_lead_minutes", s.tarhimLeadMinutes)
                    put("camera_display_enabled", if (s.cameraDisplayEnabled) 1 else 0)
                    put("camera_id_index", s.cameraIdIndex)
                    put("camera_display_mode", s.cameraDisplayMode)
                    put("camera_zoom_percent", s.cameraZoomPercent)
                    put("camera_offset_x", s.cameraOffsetX)
                    put("camera_offset_y", s.cameraOffsetY)
                    put("camera_rotation", s.cameraRotation)
                    put("camera_mirror", if (s.cameraMirror) 1 else 0)
                    put("camera_brightness", s.cameraBrightness)
                    put("camera_contrast", s.cameraContrast)
                    put("display_theme", s.displayTheme)
                    put("color_palette", s.colorPalette)
                    put("version", newVer)
                    put("created_at", if (s.createdAt > 0) s.createdAt else now)
                    put("updated_at", now)
                }, SQLiteDatabase.CONFLICT_REPLACE)
                updatedCount++
            }

            // 2. Apply prayer_schedules
            for (env in req.scheduleChanges) {
                when (env.operation) {
                    "DELETE" -> {
                        db.execSQL(
                            "UPDATE prayer_schedules SET deleted_at = ?, updated_at = ?, version = version + 1 WHERE id = ?",
                            arrayOf(now, now, env.id)
                        )
                        deletedCount++
                    }
                    "CREATE", "UPDATE" -> {
                        val p = env.payload!!
                        val newVer = env.baseVersion + 1
                        db.insertWithOnConflict("prayer_schedules", null, ContentValues().apply {
                            put("id", p.id)
                            put("date", p.date)
                            put("imsak", p.imsak)
                            put("subuh", p.subuh)
                            put("syuruq", p.syuruq)
                            put("dzuhur", p.dzuhur)
                            put("ashar", p.ashar)
                            put("maghrib", p.maghrib)
                            put("isya", p.isya)
                            put("version", newVer)
                            put("created_at", if (p.createdAt > 0) p.createdAt else now)
                            put("updated_at", now)
                            putNull("deleted_at")
                        }, SQLiteDatabase.CONFLICT_REPLACE)
                        if (env.operation == "CREATE") createdCount++ else updatedCount++
                    }
                }
            }

            // 3. Apply announcements
            for (env in req.announcementChanges) {
                when (env.operation) {
                    "DELETE" -> {
                        db.execSQL(
                            "UPDATE announcements SET deleted_at = ?, updated_at = ?, version = version + 1 WHERE id = ?",
                            arrayOf(now, now, env.id)
                        )
                        deletedCount++
                    }
                    "CREATE", "UPDATE" -> {
                        val a = env.payload!!
                        val newVer = env.baseVersion + 1
                        db.insertWithOnConflict("announcements", null, ContentValues().apply {
                            put("id", a.id)
                            put("title", a.title)
                            put("body", a.body)
                            put("start_date", a.startDate)
                            put("end_date", a.endDate)
                            put("priority", a.priority)
                            put("sort_order", a.sortOrder)
                            put("is_active", if (a.isActive) 1 else 0)
                            put("display_mode", a.displayMode)
                            put("version", newVer)
                            put("created_at", if (a.createdAt > 0) a.createdAt else now)
                            put("updated_at", now)
                            putNull("deleted_at")
                        }, SQLiteDatabase.CONFLICT_REPLACE)
                        if (env.operation == "CREATE") createdCount++ else updatedCount++
                    }
                }
            }

            // 4. Promote staged media files & update media_assets
            val filesToTrash = mutableListOf<File>()
            val existingMedia = dbHelper.getAllMediaAssets(includeDeleted = true).associateBy { it.id }

            for (env in req.mediaChanges) {
                when (env.operation) {
                    "DELETE" -> {
                        existingMedia[env.id]?.let { old ->
                            getActiveMediaFile(old.fileName)?.let { filesToTrash.add(it) }
                        }
                        db.execSQL(
                            "UPDATE media_assets SET deleted_at = ?, updated_at = ?, version = version + 1 WHERE id = ?",
                            arrayOf(now, now, env.id)
                        )
                        deletedCount++
                    }
                    "CREATE", "UPDATE" -> {
                        val m = env.payload!!
                        val staged = batch.stagedFiles[m.id]
                        if (staged != null && staged.exists()) {
                            val target = File(activeMediaDir, m.fileName)
                            if (target.exists()) target.delete()
                            if (!staged.renameTo(target)) {
                                staged.copyTo(target, overwrite = true)
                                staged.delete()
                            }
                            promotedFiles.add(target)
                        }
                        val newVer = env.baseVersion + 1
                        db.insertWithOnConflict("media_assets", null, ContentValues().apply {
                            put("id", m.id)
                            put("file_name", m.fileName)
                            put("original_name", m.originalName)
                            put("mime_type", m.mimeType)
                            put("media_type", m.mediaType)
                            put("size_bytes", m.sizeBytes)
                            put("sha256", m.sha256)
                            put("duration_sec", m.durationSec)
                            put("version", newVer)
                            put("created_at", if (m.createdAt > 0) m.createdAt else now)
                            put("updated_at", now)
                            putNull("deleted_at")
                        }, SQLiteDatabase.CONFLICT_REPLACE)
                        if (env.operation == "CREATE") createdCount++ else updatedCount++
                    }
                }
            }

            // 5. Apply playlists
            for (env in req.playlistChanges) {
                when (env.operation) {
                    "DELETE" -> {
                        db.execSQL(
                            "UPDATE playlists SET deleted_at = ?, updated_at = ?, version = version + 1 WHERE id = ?",
                            arrayOf(now, now, env.id)
                        )
                        deletedCount++
                    }
                    "CREATE", "UPDATE" -> {
                        val pl = env.payload!!
                        val newVer = env.baseVersion + 1
                        db.insertWithOnConflict("playlists", null, ContentValues().apply {
                            put("id", pl.id)
                            put("media_id", pl.mediaId)
                            put("sort_order", pl.sortOrder)
                            put("duration_sec", pl.durationSec)
                            put("is_active", if (pl.isActive) 1 else 0)
                            put("display_fit_mode", pl.displayFitMode)
                            put("version", newVer)
                            put("created_at", if (pl.createdAt > 0) pl.createdAt else now)
                            put("updated_at", now)
                            putNull("deleted_at")
                        }, SQLiteDatabase.CONFLICT_REPLACE)
                        if (env.operation == "CREATE") createdCount++ else updatedCount++
                    }
                }
            }

            // 6. Bump global sync version
            val newGlobalVersion = dbHelper.getGlobalSyncVersion() + 1
            db.insertWithOnConflict("sync_versions", null, ContentValues().apply {
                put("entity_type", "global")
                put("current_version", newGlobalVersion)
                put("last_sync_at", now)
                put("checkpoint", syncBatchId)
            }, SQLiteDatabase.CONFLICT_REPLACE)

            db.setTransactionSuccessful()

            // Move deleted media files safely to trash folder after DB commit
            for (oldFile in filesToTrash) {
                val trashTarget = File(trashMediaDir, "${now}_${oldFile.name}")
                if (!oldFile.renameTo(trashTarget)) {
                    oldFile.copyTo(trashTarget, overwrite = true)
                    oldFile.delete()
                }
            }

            val durationMs = System.currentTimeMillis() - batch.startedAtMs
            dbHelper.insertSyncLog(
                SyncLogDto(
                    timestamp = now,
                    adminDeviceName = req.adminDeviceName,
                    connectionMethod = req.connectionMethod,
                    createdCount = createdCount,
                    updatedCount = updatedCount,
                    deletedCount = deletedCount,
                    status = "SUCCESS",
                    durationMs = durationMs
                )
            )

            cleanupBatch(syncBatchId)
            onCommitSuccess()

            return SyncCommitResponse(
                ok = true,
                newGlobalSyncVersion = newGlobalVersion,
                createdCount = createdCount,
                updatedCount = updatedCount,
                deletedCount = deletedCount,
                durationMs = durationMs
            )
        } catch (e: Exception) {
            // Rollback promoted files if DB transaction fails
            promotedFiles.forEach { it.delete() }
            val durationMs = System.currentTimeMillis() - batch.startedAtMs
            dbHelper.insertSyncLog(
                SyncLogDto(
                    timestamp = now,
                    adminDeviceName = req.adminDeviceName,
                    connectionMethod = req.connectionMethod,
                    createdCount = 0,
                    updatedCount = 0,
                    deletedCount = 0,
                    status = "FAILED",
                    durationMs = durationMs,
                    errorMessage = "Rollback commit gagal: ${e.message}"
                )
            )
            cleanupBatch(syncBatchId)
            return SyncCommitResponse(
                ok = false,
                errors = listOf("Commit gagal dan telah di-rollback: ${e.message}"),
                durationMs = durationMs
            )
        } finally {
            db.endTransaction()
        }
    }

    fun abortBatch(syncBatchId: String) {
        cleanupBatch(syncBatchId)
    }

    private fun cleanupBatch(syncBatchId: String) {
        batches.remove(syncBatchId)
        File(stagingRootDir, syncBatchId).deleteRecursively()
    }

    /**
     * Local backup of structured database state (separate from routine incremental sync per PRD 11.3).
     */
    fun createLocalBackup(): File {
        val snapshot = buildSnapshot()
        val file = File(backupDir, "masjid_backup_${System.currentTimeMillis()}.json")
        file.writeText(json.encodeToString(snapshot))
        return file
    }
}
