package com.masjiddigital.tv.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.masjiddigital.shared.*
import java.text.SimpleDateFormat
import java.util.*

class MasjidDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        const val DB_NAME = "masjid_digital.db"
        const val DB_VERSION = 11
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE mosque_settings (
                id TEXT PRIMARY KEY,
                mosque_name TEXT NOT NULL,
                mosque_address TEXT NOT NULL,
                timezone TEXT NOT NULL,
                latitude REAL NOT NULL DEFAULT -7.8014,
                longitude REAL NOT NULL DEFAULT 110.3647,
                logo_file_name TEXT,
                gregorian_offset_days INTEGER NOT NULL DEFAULT 0,
                hijri_offset_days INTEGER NOT NULL DEFAULT 0,
                clock_correction_minutes INTEGER NOT NULL DEFAULT 0,
                show_seconds INTEGER NOT NULL DEFAULT 0,
                muadzin_mode INTEGER NOT NULL DEFAULT 1,
                audio_muted INTEGER NOT NULL DEFAULT 1,
                default_slide_duration_sec INTEGER NOT NULL DEFAULT 10,
                poster_interval_minutes INTEGER NOT NULL DEFAULT 0,
                slide_transition_style TEXT NOT NULL DEFAULT 'FADE',
                ticker_speed_px_per_sec INTEGER NOT NULL DEFAULT 65,
                iqomah_enabled INTEGER NOT NULL DEFAULT 1,
                iqomah_minutes INTEGER NOT NULL DEFAULT 10,
                prayer_break_enabled INTEGER NOT NULL DEFAULT 1,
                prayer_break_minutes INTEGER NOT NULL DEFAULT 15,
                power_save_enabled INTEGER NOT NULL DEFAULT 1,
                power_save_start_time TEXT NOT NULL DEFAULT '22:00',
                power_save_duration_hours INTEGER NOT NULL DEFAULT 5,
                jumat_mode_enabled INTEGER NOT NULL DEFAULT 1,
                jumat_khutbah_minutes INTEGER NOT NULL DEFAULT 35,
                jumat_khatib_name TEXT NOT NULL DEFAULT '',
                fadhilah_enabled INTEGER NOT NULL DEFAULT 1,
                fadhilah_lead_minutes INTEGER NOT NULL DEFAULT 15,
                tarhim_enabled INTEGER NOT NULL DEFAULT 1,
                tarhim_lead_minutes INTEGER NOT NULL DEFAULT 18,
                camera_display_enabled INTEGER NOT NULL DEFAULT 0,
                camera_id_index INTEGER NOT NULL DEFAULT 0,
                camera_display_mode TEXT NOT NULL DEFAULT 'FULL_SCREEN',
                camera_zoom_percent INTEGER NOT NULL DEFAULT 100,
                camera_offset_x INTEGER NOT NULL DEFAULT 0,
                camera_offset_y INTEGER NOT NULL DEFAULT 0,
                camera_rotation INTEGER NOT NULL DEFAULT 0,
                camera_mirror INTEGER NOT NULL DEFAULT 0,
                camera_brightness INTEGER NOT NULL DEFAULT 0,
                camera_contrast INTEGER NOT NULL DEFAULT 100,
                display_theme TEXT NOT NULL DEFAULT 'AL_JABBAR',
                color_palette TEXT NOT NULL DEFAULT 'DEFAULT',
                version INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE prayer_schedules (
                id TEXT PRIMARY KEY,
                date TEXT NOT NULL UNIQUE,
                imsak TEXT NOT NULL,
                subuh TEXT NOT NULL,
                syuruq TEXT NOT NULL,
                dzuhur TEXT NOT NULL,
                ashar TEXT NOT NULL,
                maghrib TEXT NOT NULL,
                isya TEXT NOT NULL,
                version INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE media_assets (
                id TEXT PRIMARY KEY,
                file_name TEXT NOT NULL,
                original_name TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                media_type TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                sha256 TEXT NOT NULL,
                duration_sec INTEGER NOT NULL DEFAULT 10,
                version INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE playlists (
                id TEXT PRIMARY KEY,
                media_id TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0,
                duration_sec INTEGER NOT NULL DEFAULT 10,
                is_active INTEGER NOT NULL DEFAULT 1,
                display_fit_mode TEXT NOT NULL DEFAULT 'CENTER_SCREEN',
                version INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE announcements (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                start_date TEXT,
                end_date TEXT,
                priority INTEGER NOT NULL DEFAULT 1,
                sort_order INTEGER NOT NULL DEFAULT 0,
                is_active INTEGER NOT NULL DEFAULT 1,
                display_mode TEXT NOT NULL DEFAULT 'TICKER',
                version INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE transfer_sessions (
                session_id TEXT PRIMARY KEY,
                admin_device_id TEXT NOT NULL,
                admin_device_name TEXT NOT NULL,
                connection_method TEXT NOT NULL,
                verification_code TEXT NOT NULL,
                session_token TEXT,
                status TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                expires_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE import_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                admin_device_name TEXT NOT NULL,
                connection_method TEXT NOT NULL,
                created_count INTEGER NOT NULL DEFAULT 0,
                updated_count INTEGER NOT NULL DEFAULT 0,
                deleted_count INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                error_message TEXT
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE sync_versions (
                entity_type TEXT PRIMARY KEY,
                current_version INTEGER NOT NULL DEFAULT 1,
                last_sync_at INTEGER NOT NULL,
                checkpoint TEXT
            )
        """.trimIndent())

        seedDefaults(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN iqomah_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN iqomah_minutes INTEGER NOT NULL DEFAULT 10")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN prayer_break_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN prayer_break_minutes INTEGER NOT NULL DEFAULT 15")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN display_theme TEXT NOT NULL DEFAULT 'AL_JABBAR'")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN color_palette TEXT NOT NULL DEFAULT 'DEFAULT'")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN latitude REAL NOT NULL DEFAULT -7.8014")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN longitude REAL NOT NULL DEFAULT 110.3647")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN logo_file_name TEXT")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN gregorian_offset_days INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN power_save_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN power_save_start_time TEXT NOT NULL DEFAULT '22:00'")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN power_save_duration_hours INTEGER NOT NULL DEFAULT 5")
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN poster_interval_minutes INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN slide_transition_style TEXT NOT NULL DEFAULT 'FADE'")
        }
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE playlists ADD COLUMN display_fit_mode TEXT NOT NULL DEFAULT 'CENTER_SCREEN'")
        }
        if (oldVersion < 8) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN jumat_mode_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN jumat_khutbah_minutes INTEGER NOT NULL DEFAULT 35")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN jumat_khatib_name TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 9) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN fadhilah_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN fadhilah_lead_minutes INTEGER NOT NULL DEFAULT 15")
        }
        if (oldVersion < 10) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN tarhim_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN tarhim_lead_minutes INTEGER NOT NULL DEFAULT 18")
        }
        if (oldVersion < 11) {
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_display_enabled INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_id_index INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_display_mode TEXT NOT NULL DEFAULT 'FULL_SCREEN'")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_zoom_percent INTEGER NOT NULL DEFAULT 100")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_offset_x INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_offset_y INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_rotation INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_mirror INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_brightness INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE mosque_settings ADD COLUMN camera_contrast INTEGER NOT NULL DEFAULT 100")
        }
    }

    private fun seedDefaults(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        db.insert("mosque_settings", null, ContentValues().apply {
            put("id", "default")
            put("mosque_name", "MASJID AL-JABBAR")
            put("mosque_address", "Prima Agung Sedayu - Yogyakarta")
            put("timezone", "Asia/Jakarta")
            put("latitude", -7.8014)
            put("longitude", 110.3647)
            putNull("logo_file_name")
            put("gregorian_offset_days", 0)
            put("hijri_offset_days", 0)
            put("clock_correction_minutes", 0)
            put("show_seconds", 0)
            put("muadzin_mode", 1)
            put("audio_muted", 1)
            put("default_slide_duration_sec", 10)
            put("poster_interval_minutes", 0)
            put("slide_transition_style", "FADE")
            put("ticker_speed_px_per_sec", 65)
            put("iqomah_enabled", 1)
            put("iqomah_minutes", 10)
            put("prayer_break_enabled", 1)
            put("prayer_break_minutes", 15)
            put("power_save_enabled", 1)
            put("power_save_start_time", "22:00")
            put("power_save_duration_hours", 5)
            put("jumat_mode_enabled", 1)
            put("jumat_khutbah_minutes", 35)
            put("jumat_khatib_name", "")
            put("fadhilah_enabled", 1)
            put("fadhilah_lead_minutes", 15)
            put("tarhim_enabled", 1)
            put("tarhim_lead_minutes", 18)
            put("camera_display_enabled", 0)
            put("camera_id_index", 0)
            put("camera_display_mode", "FULL_SCREEN")
            put("camera_zoom_percent", 100)
            put("camera_offset_x", 0)
            put("camera_offset_y", 0)
            put("camera_rotation", 0)
            put("camera_mirror", 0)
            put("camera_brightness", 0)
            put("camera_contrast", 100)
            put("display_theme", "AL_JABBAR")
            put("color_palette", "DEFAULT")
            put("version", 1L)
            put("created_at", now)
            put("updated_at", now)
        })

        // Seed 7 days starting today so TV displays real schedule immediately offline
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        for (i in 0..6) {
            val dateStr = sdf.format(cal.time)
            db.insert("prayer_schedules", null, ContentValues().apply {
                put("id", dateStr)
                put("date", dateStr)
                put("imsak", "03:47")
                put("subuh", "03:57")
                put("syuruq", "05:17")
                put("dzuhur", "11:42")
                put("ashar", "15:08")
                put("maghrib", "17:59")
                put("isya", "19:15")
                put("version", 1L)
                put("created_at", now)
                put("updated_at", now)
            })
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }

        db.insert("announcements", null, ContentValues().apply {
            put("id", "ann-default-1")
            put("title", "QS. At-Taubah: 17")
            put("body", "Tidaklah pantas orang-orang musyrik itu memakmurkan mesjid-mesjid Allah, sedang mereka mengakui bahwa mereka sendiri kafir.")
            put("priority", 1)
            put("sort_order", 1)
            put("is_active", 1)
            put("display_mode", "TICKER")
            put("version", 1L)
            put("created_at", now)
            put("updated_at", now)
        })

        db.insert("announcements", null, ContentValues().apply {
            put("id", "ann-default-2")
            put("title", "Adab Sholat")
            put("body", "Mohon luruskan dan rapatkan shaf serta nonaktifkan dering ponsel selama berada di dalam masjid.")
            put("priority", 2)
            put("sort_order", 2)
            put("is_active", 1)
            put("display_mode", "TICKER")
            put("version", 1L)
            put("created_at", now)
            put("updated_at", now)
        })

        db.insert("sync_versions", null, ContentValues().apply {
            put("entity_type", "global")
            put("current_version", 1L)
            put("last_sync_at", now)
            put("checkpoint", "initial")
        })
    }

    fun getGlobalSyncVersion(): Long {
        readableDatabase.rawQuery(
            "SELECT current_version FROM sync_versions WHERE entity_type = 'global'", null
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 1L
        }
    }

    fun getSettings(): MosqueSettingsDto {
        readableDatabase.rawQuery("SELECT * FROM mosque_settings WHERE id = 'default'", null).use { c ->
            if (c.moveToFirst()) {
                return MosqueSettingsDto(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    mosqueName = c.getString(c.getColumnIndexOrThrow("mosque_name")),
                    mosqueAddress = c.getString(c.getColumnIndexOrThrow("mosque_address")),
                    timezone = c.getString(c.getColumnIndexOrThrow("timezone")),
                    latitude = c.getDouble(c.getColumnIndexOrThrow("latitude")),
                    longitude = c.getDouble(c.getColumnIndexOrThrow("longitude")),
                    logoFileName = c.getString(c.getColumnIndexOrThrow("logo_file_name")),
                    gregorianOffsetDays = c.getInt(c.getColumnIndexOrThrow("gregorian_offset_days")),
                    hijriOffsetDays = c.getInt(c.getColumnIndexOrThrow("hijri_offset_days")),
                    clockCorrectionMinutes = c.getInt(c.getColumnIndexOrThrow("clock_correction_minutes")),
                    showSeconds = c.getInt(c.getColumnIndexOrThrow("show_seconds")) == 1,
                    muadzinMode = c.getInt(c.getColumnIndexOrThrow("muadzin_mode")) == 1,
                    audioMuted = c.getInt(c.getColumnIndexOrThrow("audio_muted")) == 1,
                    defaultSlideDurationSec = c.getInt(c.getColumnIndexOrThrow("default_slide_duration_sec")),
                    posterIntervalMinutes = c.getInt(c.getColumnIndexOrThrow("poster_interval_minutes")),
                    slideTransitionStyle = c.getString(c.getColumnIndexOrThrow("slide_transition_style")),
                    tickerSpeedPxPerSec = c.getInt(c.getColumnIndexOrThrow("ticker_speed_px_per_sec")),
                    iqomahEnabled = c.getInt(c.getColumnIndexOrThrow("iqomah_enabled")) == 1,
                    iqomahMinutes = c.getInt(c.getColumnIndexOrThrow("iqomah_minutes")),
                    prayerBreakEnabled = c.getInt(c.getColumnIndexOrThrow("prayer_break_enabled")) == 1,
                    prayerBreakMinutes = c.getInt(c.getColumnIndexOrThrow("prayer_break_minutes")),
                    powerSaveEnabled = c.getInt(c.getColumnIndexOrThrow("power_save_enabled")) == 1,
                    powerSaveStartTime = c.getString(c.getColumnIndexOrThrow("power_save_start_time")),
                    powerSaveDurationHours = c.getInt(c.getColumnIndexOrThrow("power_save_duration_hours")),
                    jumatModeEnabled = c.getInt(c.getColumnIndexOrThrow("jumat_mode_enabled")) == 1,
                    jumatKhutbahMinutes = c.getInt(c.getColumnIndexOrThrow("jumat_khutbah_minutes")),
                    jumatKhatibName = c.getString(c.getColumnIndexOrThrow("jumat_khatib_name")),
                    fadhilahEnabled = c.getInt(c.getColumnIndexOrThrow("fadhilah_enabled")) == 1,
                    fadhilahLeadMinutes = c.getInt(c.getColumnIndexOrThrow("fadhilah_lead_minutes")),
                    tarhimEnabled = c.getInt(c.getColumnIndexOrThrow("tarhim_enabled")) == 1,
                    tarhimLeadMinutes = c.getInt(c.getColumnIndexOrThrow("tarhim_lead_minutes")),
                    cameraDisplayEnabled = c.getInt(c.getColumnIndexOrThrow("camera_display_enabled")) == 1,
                    cameraIdIndex = c.getInt(c.getColumnIndexOrThrow("camera_id_index")),
                    cameraDisplayMode = c.getString(c.getColumnIndexOrThrow("camera_display_mode")),
                    cameraZoomPercent = c.getInt(c.getColumnIndexOrThrow("camera_zoom_percent")),
                    cameraOffsetX = c.getInt(c.getColumnIndexOrThrow("camera_offset_x")),
                    cameraOffsetY = c.getInt(c.getColumnIndexOrThrow("camera_offset_y")),
                    cameraRotation = c.getInt(c.getColumnIndexOrThrow("camera_rotation")),
                    cameraMirror = c.getInt(c.getColumnIndexOrThrow("camera_mirror")) == 1,
                    cameraBrightness = c.getInt(c.getColumnIndexOrThrow("camera_brightness")),
                    cameraContrast = c.getInt(c.getColumnIndexOrThrow("camera_contrast")),
                    displayTheme = c.getString(c.getColumnIndexOrThrow("display_theme")),
                    colorPalette = c.getString(c.getColumnIndexOrThrow("color_palette")),
                    version = c.getLong(c.getColumnIndexOrThrow("version")),
                    createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return MosqueSettingsDto()
    }

    fun getAllSchedules(includeDeleted: Boolean = false): List<PrayerScheduleDto> {
        val where = if (includeDeleted) "" else "WHERE deleted_at IS NULL"
        val list = mutableListOf<PrayerScheduleDto>()
        readableDatabase.rawQuery("SELECT * FROM prayer_schedules $where ORDER BY date ASC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    PrayerScheduleDto(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        date = c.getString(c.getColumnIndexOrThrow("date")),
                        imsak = c.getString(c.getColumnIndexOrThrow("imsak")),
                        subuh = c.getString(c.getColumnIndexOrThrow("subuh")),
                        syuruq = c.getString(c.getColumnIndexOrThrow("syuruq")),
                        dzuhur = c.getString(c.getColumnIndexOrThrow("dzuhur")),
                        ashar = c.getString(c.getColumnIndexOrThrow("ashar")),
                        maghrib = c.getString(c.getColumnIndexOrThrow("maghrib")),
                        isya = c.getString(c.getColumnIndexOrThrow("isya")),
                        version = c.getLong(c.getColumnIndexOrThrow("version")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
                        deletedAt = if (c.isNull(c.getColumnIndexOrThrow("deleted_at"))) null else c.getLong(c.getColumnIndexOrThrow("deleted_at"))
                    )
                )
            }
        }
        return list
    }

    fun getScheduleByDate(dateYmd: String): PrayerScheduleDto? {
        readableDatabase.rawQuery(
            "SELECT * FROM prayer_schedules WHERE date = ? AND deleted_at IS NULL",
            arrayOf(dateYmd)
        ).use { c ->
            if (c.moveToFirst()) {
                return PrayerScheduleDto(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    date = c.getString(c.getColumnIndexOrThrow("date")),
                    imsak = c.getString(c.getColumnIndexOrThrow("imsak")),
                    subuh = c.getString(c.getColumnIndexOrThrow("subuh")),
                    syuruq = c.getString(c.getColumnIndexOrThrow("syuruq")),
                    dzuhur = c.getString(c.getColumnIndexOrThrow("dzuhur")),
                    ashar = c.getString(c.getColumnIndexOrThrow("ashar")),
                    maghrib = c.getString(c.getColumnIndexOrThrow("maghrib")),
                    isya = c.getString(c.getColumnIndexOrThrow("isya")),
                    version = c.getLong(c.getColumnIndexOrThrow("version")),
                    createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return null
    }

    fun getAllAnnouncements(includeDeleted: Boolean = false): List<AnnouncementDto> {
        val where = if (includeDeleted) "" else "WHERE deleted_at IS NULL"
        val list = mutableListOf<AnnouncementDto>()
        readableDatabase.rawQuery("SELECT * FROM announcements $where ORDER BY priority ASC, sort_order ASC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    AnnouncementDto(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                        body = c.getString(c.getColumnIndexOrThrow("body")),
                        startDate = c.getString(c.getColumnIndexOrThrow("start_date")),
                        endDate = c.getString(c.getColumnIndexOrThrow("end_date")),
                        priority = c.getInt(c.getColumnIndexOrThrow("priority")),
                        sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
                        isActive = c.getInt(c.getColumnIndexOrThrow("is_active")) == 1,
                        displayMode = c.getString(c.getColumnIndexOrThrow("display_mode")),
                        version = c.getLong(c.getColumnIndexOrThrow("version")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
                        deletedAt = if (c.isNull(c.getColumnIndexOrThrow("deleted_at"))) null else c.getLong(c.getColumnIndexOrThrow("deleted_at"))
                    )
                )
            }
        }
        return list
    }

    fun getAllMediaAssets(includeDeleted: Boolean = false): List<MediaAssetDto> {
        val where = if (includeDeleted) "" else "WHERE deleted_at IS NULL"
        val list = mutableListOf<MediaAssetDto>()
        readableDatabase.rawQuery("SELECT * FROM media_assets $where ORDER BY created_at DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    MediaAssetDto(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        fileName = c.getString(c.getColumnIndexOrThrow("file_name")),
                        originalName = c.getString(c.getColumnIndexOrThrow("original_name")),
                        mimeType = c.getString(c.getColumnIndexOrThrow("mime_type")),
                        mediaType = c.getString(c.getColumnIndexOrThrow("media_type")),
                        sizeBytes = c.getLong(c.getColumnIndexOrThrow("size_bytes")),
                        sha256 = c.getString(c.getColumnIndexOrThrow("sha256")),
                        durationSec = c.getInt(c.getColumnIndexOrThrow("duration_sec")),
                        version = c.getLong(c.getColumnIndexOrThrow("version")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
                        deletedAt = if (c.isNull(c.getColumnIndexOrThrow("deleted_at"))) null else c.getLong(c.getColumnIndexOrThrow("deleted_at"))
                    )
                )
            }
        }
        return list
    }

    fun getAllPlaylists(includeDeleted: Boolean = false): List<PlaylistItemDto> {
        val where = if (includeDeleted) "" else "WHERE deleted_at IS NULL"
        val list = mutableListOf<PlaylistItemDto>()
        readableDatabase.rawQuery("SELECT * FROM playlists $where ORDER BY sort_order ASC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    PlaylistItemDto(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        mediaId = c.getString(c.getColumnIndexOrThrow("media_id")),
                        sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
                        durationSec = c.getInt(c.getColumnIndexOrThrow("duration_sec")),
                        isActive = c.getInt(c.getColumnIndexOrThrow("is_active")) == 1,
                        displayFitMode = c.getString(c.getColumnIndexOrThrow("display_fit_mode")),
                        version = c.getLong(c.getColumnIndexOrThrow("version")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
                        deletedAt = if (c.isNull(c.getColumnIndexOrThrow("deleted_at"))) null else c.getLong(c.getColumnIndexOrThrow("deleted_at"))
                    )
                )
            }
        }
        return list
    }

    fun getSyncLogs(limit: Int = 50): List<SyncLogDto> {
        val list = mutableListOf<SyncLogDto>()
        readableDatabase.rawQuery(
            "SELECT * FROM import_logs ORDER BY timestamp DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SyncLogDto(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        timestamp = c.getLong(c.getColumnIndexOrThrow("timestamp")),
                        adminDeviceName = c.getString(c.getColumnIndexOrThrow("admin_device_name")),
                        connectionMethod = c.getString(c.getColumnIndexOrThrow("connection_method")),
                        createdCount = c.getInt(c.getColumnIndexOrThrow("created_count")),
                        updatedCount = c.getInt(c.getColumnIndexOrThrow("updated_count")),
                        deletedCount = c.getInt(c.getColumnIndexOrThrow("deleted_count")),
                        status = c.getString(c.getColumnIndexOrThrow("status")),
                        durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms")),
                        errorMessage = c.getString(c.getColumnIndexOrThrow("error_message"))
                    )
                )
            }
        }
        return list
    }

    fun insertSyncLog(log: SyncLogDto) {
        writableDatabase.insert("import_logs", null, ContentValues().apply {
            put("timestamp", log.timestamp)
            put("admin_device_name", log.adminDeviceName)
            put("connection_method", log.connectionMethod)
            put("created_count", log.createdCount)
            put("updated_count", log.updatedCount)
            put("deleted_count", log.deletedCount)
            put("status", log.status)
            put("duration_ms", log.durationMs)
            put("error_message", log.errorMessage)
        })
    }

    fun recordTransferSession(
        sessionId: String,
        adminDeviceId: String,
        adminDeviceName: String,
        method: String,
        verificationCode: String,
        status: String,
        expiresAt: Long
    ) {
        writableDatabase.insertWithOnConflict("transfer_sessions", null, ContentValues().apply {
            put("session_id", sessionId)
            put("admin_device_id", adminDeviceId)
            put("admin_device_name", adminDeviceName)
            put("connection_method", method)
            put("verification_code", verificationCode)
            put("status", status)
            put("created_at", System.currentTimeMillis())
            put("expires_at", expiresAt)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateTransferSessionStatus(sessionId: String, status: String) {
        writableDatabase.update(
            "transfer_sessions",
            ContentValues().apply { put("status", status) },
            "session_id = ?",
            arrayOf(sessionId)
        )
    }

    private fun bumpGlobalSyncVersion(db: SQLiteDatabase, checkpoint: String) {
        val now = System.currentTimeMillis()
        val nextVer = getGlobalSyncVersion() + 1
        db.insertWithOnConflict("sync_versions", null, ContentValues().apply {
            put("entity_type", "global")
            put("current_version", nextVer)
            put("last_sync_at", now)
            put("checkpoint", checkpoint)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun saveSettingsDirect(s: MosqueSettingsDto) {
        val now = System.currentTimeMillis()
        val nextVer = getSettings().version + 1
        val db = writableDatabase
        db.beginTransaction()
        try {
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
                put("version", nextVer)
                put("created_at", if (s.createdAt > 0) s.createdAt else now)
                put("updated_at", now)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            bumpGlobalSyncVersion(db, "tv_admin_settings")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun upsertScheduleDirect(p: PrayerScheduleDto) {
        val now = System.currentTimeMillis()
        val existing = getAllSchedules(includeDeleted = true).find { it.id == p.id }
        val nextVer = (existing?.version ?: 0L) + 1
        val db = writableDatabase
        db.beginTransaction()
        try {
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
                put("version", nextVer)
                put("created_at", existing?.createdAt ?: now)
                put("updated_at", now)
                putNull("deleted_at")
            }, SQLiteDatabase.CONFLICT_REPLACE)
            bumpGlobalSyncVersion(db, "tv_admin_schedule")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun upsertAnnouncementDirect(a: AnnouncementDto) {
        val now = System.currentTimeMillis()
        val existing = getAllAnnouncements(includeDeleted = true).find { it.id == a.id }
        val nextVer = (existing?.version ?: 0L) + 1
        val db = writableDatabase
        db.beginTransaction()
        try {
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
                put("version", nextVer)
                put("created_at", existing?.createdAt ?: now)
                put("updated_at", now)
                putNull("deleted_at")
            }, SQLiteDatabase.CONFLICT_REPLACE)
            bumpGlobalSyncVersion(db, "tv_admin_announcement")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteAnnouncementDirect(id: String) {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL(
                "UPDATE announcements SET deleted_at = ?, updated_at = ?, version = version + 1 WHERE id = ?",
                arrayOf(now, now, id)
            )
            bumpGlobalSyncVersion(db, "tv_admin_del_announcement")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun addPosterSlideDirect(media: MediaAssetDto, durationSec: Int = 10, displayFitMode: String = "CENTER_SCREEN") {
        val now = System.currentTimeMillis()
        val nextOrder = (getAllPlaylists().maxOfOrNull { it.sortOrder } ?: -1) + 1
        val plId = "pl_tv_${UUID.randomUUID().toString().take(8)}"
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("media_assets", null, ContentValues().apply {
                put("id", media.id)
                put("file_name", media.fileName)
                put("original_name", media.originalName)
                put("mime_type", media.mimeType)
                put("media_type", media.mediaType)
                put("size_bytes", media.sizeBytes)
                put("sha256", media.sha256)
                put("duration_sec", durationSec)
                put("version", 1L)
                put("created_at", now)
                put("updated_at", now)
                putNull("deleted_at")
            }, SQLiteDatabase.CONFLICT_REPLACE)

            db.insertWithOnConflict("playlists", null, ContentValues().apply {
                put("id", plId)
                put("media_id", media.id)
                put("sort_order", nextOrder)
                put("duration_sec", durationSec)
                put("is_active", 1)
                put("display_fit_mode", displayFitMode)
                put("version", 1L)
                put("created_at", now)
                put("updated_at", now)
                putNull("deleted_at")
            }, SQLiteDatabase.CONFLICT_REPLACE)

            bumpGlobalSyncVersion(db, "tv_admin_add_poster")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun updatePlaylistDirect(item: PlaylistItemDto) {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.update("playlists", ContentValues().apply {
                put("sort_order", item.sortOrder)
                put("duration_sec", item.durationSec)
                put("is_active", if (item.isActive) 1 else 0)
                put("display_fit_mode", item.displayFitMode)
                put("version", item.version + 1)
                put("updated_at", now)
            }, "id = ?", arrayOf(item.id))
            bumpGlobalSyncVersion(db, "tv_admin_update_poster")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deletePosterSlideDirect(playlistId: String, mediaId: String) {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL(
                "UPDATE playlists SET deleted_at = ?, updated_at = ?, version = version + 1 WHERE id = ?",
                arrayOf(now, now, playlistId)
            )
            db.execSQL(
                "UPDATE media_assets SET deleted_at = ?, updated_at = ?, version = version + 1 WHERE id = ?",
                arrayOf(now, now, mediaId)
            )
            bumpGlobalSyncVersion(db, "tv_admin_del_poster")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun buildDisplayState(mediaBaseUrl: String, syncStatusText: String? = null, clockOffsetMs: Long = 0L): DisplayStatePayload {
        val settings = getSettings()
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        if (clockOffsetMs != 0L) {
            cal.timeInMillis = System.currentTimeMillis() + clockOffsetMs
        }
        val todayStr = sdf.format(cal.time)
        cal.add(Calendar.DAY_OF_MONTH, 1)
        val tomorrowStr = sdf.format(cal.time)

        val todaySchedule = getScheduleByDate(todayStr) ?: getAllSchedules().firstOrNull()
        val tomorrowSchedule = getScheduleByDate(tomorrowStr) ?: todaySchedule
        val announcements = getAllAnnouncements().filter { it.isActive }
        val mediaById = getAllMediaAssets().associateBy { it.id }
        val playlistMedia = getAllPlaylists()
            .filter { it.isActive }
            .sortedBy { it.sortOrder }
            .mapNotNull { item ->
                val media = mediaById[item.mediaId] ?: return@mapNotNull null
                DisplayMediaItem(
                    id = media.id,
                    url = "$mediaBaseUrl/media/${media.fileName}",
                    mediaType = media.mediaType,
                    durationSec = item.durationSec,
                    title = media.originalName,
                    displayFitMode = item.displayFitMode
                )
            }

        val logoUrl = settings.logoFileName?.takeIf { it.isNotBlank() }?.let { "$mediaBaseUrl/media/$it" }

        return DisplayStatePayload(
            settings = settings,
            todaySchedule = todaySchedule,
            tomorrowSchedule = tomorrowSchedule,
            announcements = announcements,
            playlistMedia = playlistMedia,
            logoUrl = logoUrl,
            clockOffsetMs = clockOffsetMs,
            syncStatusText = syncStatusText,
            mediaBaseUrl = mediaBaseUrl
        )
    }
}
