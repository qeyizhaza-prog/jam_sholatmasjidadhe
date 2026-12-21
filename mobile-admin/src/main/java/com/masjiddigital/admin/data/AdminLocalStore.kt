package com.masjiddigital.admin.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.masjiddigital.shared.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

data class TrackedItem<T>(
    val data: T,
    val syncState: String, // UNCHANGED, CREATED, UPDATED, DELETED
    val baseVersion: Long,
    val localFilePath: String? = null
)

data class ConnectedTvSession(
    val deviceId: String,
    val tvName: String,
    val hostIp: String,
    val port: Int,
    val sessionToken: String,
    val tokenExpiresAt: Long,
    val connectionMethod: String,
    val bluetoothSupported: Boolean = false,
    val bluetoothAddress: String? = null
) {
    fun isTokenValid(): Boolean = sessionToken.isNotBlank() && System.currentTimeMillis() < tokenExpiresAt
}

data class PendingChangeSummary(
    val createdCount: Int,
    val updatedCount: Int,
    val deletedCount: Int,
    val mediaUploadCount: Int
) {
    val totalChanges: Int get() = createdCount + updatedCount + deletedCount
}

class AdminLocalStore(private val context: Context) :
    SQLiteOpenHelper(context, "masjid_admin_local.db", null, 11) {

    private val prefs = context.getSharedPreferences("masjid_admin_prefs", Context.MODE_PRIVATE)
    val localMediaDir: File = File(context.filesDir, "admin_media").apply { mkdirs() }

    val adminDeviceId: String
        get() = prefs.getString("admin_device_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("admin_device_id", it).apply()
        }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE settings_draft (
                id TEXT PRIMARY KEY,
                mosque_name TEXT NOT NULL,
                mosque_address TEXT NOT NULL,
                timezone TEXT NOT NULL,
                latitude REAL NOT NULL DEFAULT -7.8014,
                longitude REAL NOT NULL DEFAULT 110.3647,
                logo_file_name TEXT,
                gregorian_offset_days INTEGER NOT NULL DEFAULT 0,
                hijri_offset_days INTEGER NOT NULL,
                clock_correction_minutes INTEGER NOT NULL,
                show_seconds INTEGER NOT NULL,
                muadzin_mode INTEGER NOT NULL,
                audio_muted INTEGER NOT NULL,
                default_slide_duration_sec INTEGER NOT NULL,
                poster_interval_minutes INTEGER NOT NULL DEFAULT 0,
                slide_transition_style TEXT NOT NULL DEFAULT 'FADE',
                ticker_speed_px_per_sec INTEGER NOT NULL,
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
                base_version INTEGER NOT NULL DEFAULT 1,
                sync_state TEXT NOT NULL DEFAULT 'UNCHANGED',
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE schedules_draft (
                id TEXT PRIMARY KEY,
                date TEXT NOT NULL,
                imsak TEXT NOT NULL,
                subuh TEXT NOT NULL,
                syuruq TEXT NOT NULL,
                dzuhur TEXT NOT NULL,
                ashar TEXT NOT NULL,
                maghrib TEXT NOT NULL,
                isya TEXT NOT NULL,
                base_version INTEGER NOT NULL DEFAULT 0,
                sync_state TEXT NOT NULL DEFAULT 'CREATED',
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE announcements_draft (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                start_date TEXT,
                end_date TEXT,
                priority INTEGER NOT NULL,
                sort_order INTEGER NOT NULL,
                is_active INTEGER NOT NULL,
                display_mode TEXT NOT NULL,
                base_version INTEGER NOT NULL DEFAULT 0,
                sync_state TEXT NOT NULL DEFAULT 'CREATED',
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE media_draft (
                id TEXT PRIMARY KEY,
                file_name TEXT NOT NULL,
                original_name TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                media_type TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                sha256 TEXT NOT NULL,
                duration_sec INTEGER NOT NULL,
                local_file_path TEXT,
                base_version INTEGER NOT NULL DEFAULT 0,
                sync_state TEXT NOT NULL DEFAULT 'CREATED',
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE playlists_draft (
                id TEXT PRIMARY KEY,
                media_id TEXT NOT NULL,
                sort_order INTEGER NOT NULL,
                duration_sec INTEGER NOT NULL,
                is_active INTEGER NOT NULL,
                display_fit_mode TEXT NOT NULL DEFAULT 'CENTER_SCREEN',
                base_version INTEGER NOT NULL DEFAULT 0,
                sync_state TEXT NOT NULL DEFAULT 'CREATED',
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE sync_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                admin_device_name TEXT NOT NULL,
                connection_method TEXT NOT NULL,
                created_count INTEGER NOT NULL,
                updated_count INTEGER NOT NULL,
                deleted_count INTEGER NOT NULL,
                status TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                error_message TEXT
            )
        """.trimIndent())

        seedInitialDefaults(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN iqomah_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN iqomah_minutes INTEGER NOT NULL DEFAULT 10")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN prayer_break_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN prayer_break_minutes INTEGER NOT NULL DEFAULT 15")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN display_theme TEXT NOT NULL DEFAULT 'AL_JABBAR'")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN color_palette TEXT NOT NULL DEFAULT 'DEFAULT'")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN latitude REAL NOT NULL DEFAULT -7.8014")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN longitude REAL NOT NULL DEFAULT 110.3647")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN logo_file_name TEXT")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN gregorian_offset_days INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN power_save_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN power_save_start_time TEXT NOT NULL DEFAULT '22:00'")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN power_save_duration_hours INTEGER NOT NULL DEFAULT 5")
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN poster_interval_minutes INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN slide_transition_style TEXT NOT NULL DEFAULT 'FADE'")
        }
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE playlists_draft ADD COLUMN display_fit_mode TEXT NOT NULL DEFAULT 'CENTER_SCREEN'")
        }
        if (oldVersion < 8) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN jumat_mode_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN jumat_khutbah_minutes INTEGER NOT NULL DEFAULT 35")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN jumat_khatib_name TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 9) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN fadhilah_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN fadhilah_lead_minutes INTEGER NOT NULL DEFAULT 15")
        }
        if (oldVersion < 10) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN tarhim_enabled INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN tarhim_lead_minutes INTEGER NOT NULL DEFAULT 18")
        }
        if (oldVersion < 11) {
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_display_enabled INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_id_index INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_display_mode TEXT NOT NULL DEFAULT 'FULL_SCREEN'")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_zoom_percent INTEGER NOT NULL DEFAULT 100")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_offset_x INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_offset_y INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_rotation INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_mirror INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_brightness INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE settings_draft ADD COLUMN camera_contrast INTEGER NOT NULL DEFAULT 100")
        }
    }

    private fun seedInitialDefaults(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        db.insert("settings_draft", null, ContentValues().apply {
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
            put("base_version", 1L)
            put("sync_state", SyncState.UNCHANGED)
            put("updated_at", now)
        })

        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val today = sdf.format(Date())
        db.insert("schedules_draft", null, ContentValues().apply {
            put("id", today)
            put("date", today)
            put("imsak", "03:47")
            put("subuh", "03:57")
            put("syuruq", "05:17")
            put("dzuhur", "11:42")
            put("ashar", "15:08")
            put("maghrib", "17:59")
            put("isya", "19:15")
            put("base_version", 1L)
            put("sync_state", SyncState.UNCHANGED)
            put("updated_at", now)
        })
    }

    // Connected TV Session Persistence
    fun saveSession(session: ConnectedTvSession) {
        prefs.edit()
            .putString("tv_device_id", session.deviceId)
            .putString("tv_name", session.tvName)
            .putString("tv_host_ip", session.hostIp)
            .putInt("tv_port", session.port)
            .putString("tv_session_token", session.sessionToken)
            .putLong("tv_token_expires_at", session.tokenExpiresAt)
            .putString("tv_conn_method", session.connectionMethod)
            .putBoolean("tv_bt_supported", session.bluetoothSupported)
            .putString("tv_bt_address", session.bluetoothAddress)
            .apply()
    }

    fun getSession(): ConnectedTvSession? {
        val ip = prefs.getString("tv_host_ip", null)
        val btAddr = prefs.getString("tv_bt_address", null)
        if (ip == null && btAddr == null) return null
        return ConnectedTvSession(
            deviceId = prefs.getString("tv_device_id", "").orEmpty(),
            tvName = prefs.getString("tv_name", "TV Masjid").orEmpty(),
            hostIp = ip.orEmpty(),
            port = prefs.getInt("tv_port", ProtocolConstants.DEFAULT_HTTP_PORT),
            sessionToken = prefs.getString("tv_session_token", "").orEmpty(),
            tokenExpiresAt = prefs.getLong("tv_token_expires_at", 0L),
            connectionMethod = prefs.getString("tv_conn_method", ConnectionMethod.WIFI_LAN).orEmpty(),
            bluetoothSupported = prefs.getBoolean("tv_bt_supported", false),
            bluetoothAddress = btAddr
        )
    }

    fun clearSession() {
        prefs.edit().remove("tv_session_token").remove("tv_token_expires_at").apply()
    }

    // Settings
    fun getSettingsTracked(): TrackedItem<MosqueSettingsDto> {
        readableDatabase.rawQuery("SELECT * FROM settings_draft WHERE id = 'default'", null).use { c ->
            if (c.moveToFirst()) {
                val dto = MosqueSettingsDto(
                    id = "default",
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
                    version = c.getLong(c.getColumnIndexOrThrow("base_version")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
                return TrackedItem(dto, c.getString(c.getColumnIndexOrThrow("sync_state")), dto.version)
            }
        }
        return TrackedItem(MosqueSettingsDto(), SyncState.UNCHANGED, 1L)
    }

    fun saveSettingsLocal(settings: MosqueSettingsDto) {
        val current = getSettingsTracked()
        writableDatabase.insertWithOnConflict("settings_draft", null, ContentValues().apply {
            put("id", "default")
            put("mosque_name", settings.mosqueName)
            put("mosque_address", settings.mosqueAddress)
            put("timezone", settings.timezone)
            put("latitude", settings.latitude)
            put("longitude", settings.longitude)
            put("logo_file_name", settings.logoFileName)
            put("gregorian_offset_days", settings.gregorianOffsetDays)
            put("hijri_offset_days", settings.hijriOffsetDays)
            put("clock_correction_minutes", settings.clockCorrectionMinutes)
            put("show_seconds", if (settings.showSeconds) 1 else 0)
            put("muadzin_mode", if (settings.muadzinMode) 1 else 0)
            put("audio_muted", if (settings.audioMuted) 1 else 0)
            put("default_slide_duration_sec", settings.defaultSlideDurationSec)
            put("poster_interval_minutes", settings.posterIntervalMinutes)
            put("slide_transition_style", settings.slideTransitionStyle)
            put("ticker_speed_px_per_sec", settings.tickerSpeedPxPerSec)
            put("iqomah_enabled", if (settings.iqomahEnabled) 1 else 0)
            put("iqomah_minutes", settings.iqomahMinutes)
            put("prayer_break_enabled", if (settings.prayerBreakEnabled) 1 else 0)
            put("prayer_break_minutes", settings.prayerBreakMinutes)
            put("power_save_enabled", if (settings.powerSaveEnabled) 1 else 0)
            put("power_save_start_time", settings.powerSaveStartTime)
            put("power_save_duration_hours", settings.powerSaveDurationHours)
            put("jumat_mode_enabled", if (settings.jumatModeEnabled) 1 else 0)
            put("jumat_khutbah_minutes", settings.jumatKhutbahMinutes)
            put("jumat_khatib_name", settings.jumatKhatibName)
            put("fadhilah_enabled", if (settings.fadhilahEnabled) 1 else 0)
            put("fadhilah_lead_minutes", settings.fadhilahLeadMinutes)
            put("tarhim_enabled", if (settings.tarhimEnabled) 1 else 0)
            put("tarhim_lead_minutes", settings.tarhimLeadMinutes)
            put("camera_display_enabled", if (settings.cameraDisplayEnabled) 1 else 0)
            put("camera_id_index", settings.cameraIdIndex)
            put("camera_display_mode", settings.cameraDisplayMode)
            put("camera_zoom_percent", settings.cameraZoomPercent)
            put("camera_offset_x", settings.cameraOffsetX)
            put("camera_offset_y", settings.cameraOffsetY)
            put("camera_rotation", settings.cameraRotation)
            put("camera_mirror", if (settings.cameraMirror) 1 else 0)
            put("camera_brightness", settings.cameraBrightness)
            put("camera_contrast", settings.cameraContrast)
            put("display_theme", settings.displayTheme)
            put("color_palette", settings.colorPalette)
            put("base_version", current.baseVersion)
            put("sync_state", SyncState.UPDATED)
            put("updated_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // Schedules
    fun getSchedulesTracked(includeDeleted: Boolean = false): List<TrackedItem<PrayerScheduleDto>> {
        val where = if (includeDeleted) "" else "WHERE sync_state != 'DELETED'"
        val list = mutableListOf<TrackedItem<PrayerScheduleDto>>()
        readableDatabase.rawQuery("SELECT * FROM schedules_draft $where ORDER BY date ASC", null).use { c ->
            while (c.moveToNext()) {
                val baseVer = c.getLong(c.getColumnIndexOrThrow("base_version"))
                val dto = PrayerScheduleDto(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    date = c.getString(c.getColumnIndexOrThrow("date")),
                    imsak = c.getString(c.getColumnIndexOrThrow("imsak")),
                    subuh = c.getString(c.getColumnIndexOrThrow("subuh")),
                    syuruq = c.getString(c.getColumnIndexOrThrow("syuruq")),
                    dzuhur = c.getString(c.getColumnIndexOrThrow("dzuhur")),
                    ashar = c.getString(c.getColumnIndexOrThrow("ashar")),
                    maghrib = c.getString(c.getColumnIndexOrThrow("maghrib")),
                    isya = c.getString(c.getColumnIndexOrThrow("isya")),
                    version = baseVer,
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
                list.add(TrackedItem(dto, c.getString(c.getColumnIndexOrThrow("sync_state")), baseVer))
            }
        }
        return list
    }

    fun upsertScheduleLocal(schedule: PrayerScheduleDto) {
        val existing = getSchedulesTracked(includeDeleted = true).find { it.data.id == schedule.id }
        val nextState = when {
            existing == null -> SyncState.CREATED
            existing.syncState == SyncState.CREATED -> SyncState.CREATED
            else -> SyncState.UPDATED
        }
        val baseVer = existing?.baseVersion ?: 0L
        writableDatabase.insertWithOnConflict("schedules_draft", null, ContentValues().apply {
            put("id", schedule.id)
            put("date", schedule.date)
            put("imsak", schedule.imsak)
            put("subuh", schedule.subuh)
            put("syuruq", schedule.syuruq)
            put("dzuhur", schedule.dzuhur)
            put("ashar", schedule.ashar)
            put("maghrib", schedule.maghrib)
            put("isya", schedule.isya)
            put("base_version", baseVer)
            put("sync_state", nextState)
            put("updated_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteScheduleLocal(id: String) {
        val existing = getSchedulesTracked(includeDeleted = true).find { it.data.id == id } ?: return
        if (existing.syncState == SyncState.CREATED) {
            writableDatabase.delete("schedules_draft", "id = ?", arrayOf(id))
        } else {
            writableDatabase.update(
                "schedules_draft",
                ContentValues().apply {
                    put("sync_state", SyncState.DELETED)
                    put("updated_at", System.currentTimeMillis())
                },
                "id = ?",
                arrayOf(id)
            )
        }
    }

    // Announcements
    fun getAnnouncementsTracked(includeDeleted: Boolean = false): List<TrackedItem<AnnouncementDto>> {
        val where = if (includeDeleted) "" else "WHERE sync_state != 'DELETED'"
        val list = mutableListOf<TrackedItem<AnnouncementDto>>()
        readableDatabase.rawQuery("SELECT * FROM announcements_draft $where ORDER BY priority ASC, sort_order ASC", null).use { c ->
            while (c.moveToNext()) {
                val baseVer = c.getLong(c.getColumnIndexOrThrow("base_version"))
                val dto = AnnouncementDto(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    title = c.getString(c.getColumnIndexOrThrow("title")),
                    body = c.getString(c.getColumnIndexOrThrow("body")),
                    startDate = c.getString(c.getColumnIndexOrThrow("start_date")),
                    endDate = c.getString(c.getColumnIndexOrThrow("end_date")),
                    priority = c.getInt(c.getColumnIndexOrThrow("priority")),
                    sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
                    isActive = c.getInt(c.getColumnIndexOrThrow("is_active")) == 1,
                    displayMode = c.getString(c.getColumnIndexOrThrow("display_mode")),
                    version = baseVer,
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
                list.add(TrackedItem(dto, c.getString(c.getColumnIndexOrThrow("sync_state")), baseVer))
            }
        }
        return list
    }

    fun upsertAnnouncementLocal(ann: AnnouncementDto) {
        val existing = getAnnouncementsTracked(includeDeleted = true).find { it.data.id == ann.id }
        val nextState = when {
            existing == null -> SyncState.CREATED
            existing.syncState == SyncState.CREATED -> SyncState.CREATED
            else -> SyncState.UPDATED
        }
        writableDatabase.insertWithOnConflict("announcements_draft", null, ContentValues().apply {
            put("id", ann.id)
            put("title", ann.title)
            put("body", ann.body)
            put("start_date", ann.startDate)
            put("end_date", ann.endDate)
            put("priority", ann.priority)
            put("sort_order", ann.sortOrder)
            put("is_active", if (ann.isActive) 1 else 0)
            put("display_mode", ann.displayMode)
            put("base_version", existing?.baseVersion ?: 0L)
            put("sync_state", nextState)
            put("updated_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteAnnouncementLocal(id: String) {
        val existing = getAnnouncementsTracked(includeDeleted = true).find { it.data.id == id } ?: return
        if (existing.syncState == SyncState.CREATED) {
            writableDatabase.delete("announcements_draft", "id = ?", arrayOf(id))
        } else {
            writableDatabase.update(
                "announcements_draft",
                ContentValues().apply { put("sync_state", SyncState.DELETED); put("updated_at", System.currentTimeMillis()) },
                "id = ?",
                arrayOf(id)
            )
        }
    }

    // Media & Playlists
    fun getMediaTracked(includeDeleted: Boolean = false): List<TrackedItem<MediaAssetDto>> {
        val where = if (includeDeleted) "" else "WHERE sync_state != 'DELETED'"
        val list = mutableListOf<TrackedItem<MediaAssetDto>>()
        readableDatabase.rawQuery("SELECT * FROM media_draft $where ORDER BY updated_at DESC", null).use { c ->
            while (c.moveToNext()) {
                val baseVer = c.getLong(c.getColumnIndexOrThrow("base_version"))
                val dto = MediaAssetDto(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    fileName = c.getString(c.getColumnIndexOrThrow("file_name")),
                    originalName = c.getString(c.getColumnIndexOrThrow("original_name")),
                    mimeType = c.getString(c.getColumnIndexOrThrow("mime_type")),
                    mediaType = c.getString(c.getColumnIndexOrThrow("media_type")),
                    sizeBytes = c.getLong(c.getColumnIndexOrThrow("size_bytes")),
                    sha256 = c.getString(c.getColumnIndexOrThrow("sha256")),
                    durationSec = c.getInt(c.getColumnIndexOrThrow("duration_sec")),
                    version = baseVer,
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
                list.add(
                    TrackedItem(
                        data = dto,
                        syncState = c.getString(c.getColumnIndexOrThrow("sync_state")),
                        baseVersion = baseVer,
                        localFilePath = c.getString(c.getColumnIndexOrThrow("local_file_path"))
                    )
                )
            }
        }
        return list
    }

    fun addMediaAndPlaylistLocal(media: MediaAssetDto, localFilePath: String) {
        val now = System.currentTimeMillis()
        writableDatabase.insertWithOnConflict("media_draft", null, ContentValues().apply {
            put("id", media.id)
            put("file_name", media.fileName)
            put("original_name", media.originalName)
            put("mime_type", media.mimeType)
            put("media_type", media.mediaType)
            put("size_bytes", media.sizeBytes)
            put("sha256", media.sha256)
            put("duration_sec", media.durationSec)
            put("local_file_path", localFilePath)
            put("base_version", 0L)
            put("sync_state", SyncState.CREATED)
            put("updated_at", now)
        }, SQLiteDatabase.CONFLICT_REPLACE)

        val nextOrder = getPlaylistsTracked().size
        val plId = "pl_${UUID.randomUUID().toString().take(8)}"
        writableDatabase.insertWithOnConflict("playlists_draft", null, ContentValues().apply {
            put("id", plId)
            put("media_id", media.id)
            put("sort_order", nextOrder)
            put("duration_sec", media.durationSec)
            put("is_active", 1)
            put("display_fit_mode", "CENTER_SCREEN")
            put("base_version", 0L)
            put("sync_state", SyncState.CREATED)
            put("updated_at", now)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getPlaylistsTracked(includeDeleted: Boolean = false): List<TrackedItem<PlaylistItemDto>> {
        val where = if (includeDeleted) "" else "WHERE sync_state != 'DELETED'"
        val list = mutableListOf<TrackedItem<PlaylistItemDto>>()
        readableDatabase.rawQuery("SELECT * FROM playlists_draft $where ORDER BY sort_order ASC", null).use { c ->
            while (c.moveToNext()) {
                val baseVer = c.getLong(c.getColumnIndexOrThrow("base_version"))
                val dto = PlaylistItemDto(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    mediaId = c.getString(c.getColumnIndexOrThrow("media_id")),
                    sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
                    durationSec = c.getInt(c.getColumnIndexOrThrow("duration_sec")),
                    isActive = c.getInt(c.getColumnIndexOrThrow("is_active")) == 1,
                    displayFitMode = c.getString(c.getColumnIndexOrThrow("display_fit_mode")),
                    version = baseVer,
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
                list.add(TrackedItem(dto, c.getString(c.getColumnIndexOrThrow("sync_state")), baseVer))
            }
        }
        return list
    }

    fun updatePlaylistItemLocal(item: PlaylistItemDto) {
        val existing = getPlaylistsTracked(includeDeleted = true).find { it.data.id == item.id } ?: return
        val nextState = if (existing.syncState == SyncState.CREATED) SyncState.CREATED else SyncState.UPDATED
        writableDatabase.update("playlists_draft", ContentValues().apply {
            put("sort_order", item.sortOrder)
            put("duration_sec", item.durationSec)
            put("is_active", if (item.isActive) 1 else 0)
            put("display_fit_mode", item.displayFitMode)
            put("sync_state", nextState)
            put("updated_at", System.currentTimeMillis())
        }, "id = ?", arrayOf(item.id))
    }

    fun deleteMediaAndPlaylistLocal(mediaId: String) {
        // Delete playlist entries referencing this media first (PRD 8.6 reference integrity)
        getPlaylistsTracked(includeDeleted = true).filter { it.data.mediaId == mediaId }.forEach { pl ->
            if (pl.syncState == SyncState.CREATED) {
                writableDatabase.delete("playlists_draft", "id = ?", arrayOf(pl.data.id))
            } else {
                writableDatabase.update(
                    "playlists_draft",
                    ContentValues().apply { put("sync_state", SyncState.DELETED); put("updated_at", System.currentTimeMillis()) },
                    "id = ?",
                    arrayOf(pl.data.id)
                )
            }
        }

        val media = getMediaTracked(includeDeleted = true).find { it.data.id == mediaId } ?: return
        if (media.syncState == SyncState.CREATED) {
            writableDatabase.delete("media_draft", "id = ?", arrayOf(mediaId))
            media.localFilePath?.let { File(it).delete() }
        } else {
            writableDatabase.update(
                "media_draft",
                ContentValues().apply { put("sync_state", SyncState.DELETED); put("updated_at", System.currentTimeMillis()) },
                "id = ?",
                arrayOf(mediaId)
            )
        }
    }

    fun getPendingChangeSummary(): PendingChangeSummary {
        var created = 0
        var updated = 0
        var deleted = 0
        var mediaUploads = 0

        if (getSettingsTracked().syncState == SyncState.UPDATED) updated++

        val allLists = listOf(
            getSchedulesTracked(true).map { it.syncState },
            getAnnouncementsTracked(true).map { it.syncState },
            getPlaylistsTracked(true).map { it.syncState }
        )
        for (states in allLists) {
            for (st in states) {
                when (st) {
                    SyncState.CREATED -> created++
                    SyncState.UPDATED -> updated++
                    SyncState.DELETED -> deleted++
                }
            }
        }

        for (m in getMediaTracked(true)) {
            when (m.syncState) {
                SyncState.CREATED -> { created++; mediaUploads++ }
                SyncState.UPDATED -> { updated++; mediaUploads++ }
                SyncState.DELETED -> deleted++
            }
        }

        return PendingChangeSummary(created, updated, deleted, mediaUploads)
    }

    /**
     * Replaces local store with fresh TV snapshot (after initial pairing, commit, or conflict reload).
     */
    fun applyTvSnapshot(snapshot: SyncSnapshotResponse) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val s = snapshot.settings
            db.insertWithOnConflict("settings_draft", null, ContentValues().apply {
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
                put("base_version", s.version)
                put("sync_state", SyncState.UNCHANGED)
                put("updated_at", now)
            }, SQLiteDatabase.CONFLICT_REPLACE)

            db.delete("schedules_draft", null, null)
            for (sc in snapshot.schedules) {
                db.insert("schedules_draft", null, ContentValues().apply {
                    put("id", sc.id)
                    put("date", sc.date)
                    put("imsak", sc.imsak)
                    put("subuh", sc.subuh)
                    put("syuruq", sc.syuruq)
                    put("dzuhur", sc.dzuhur)
                    put("ashar", sc.ashar)
                    put("maghrib", sc.maghrib)
                    put("isya", sc.isya)
                    put("base_version", sc.version)
                    put("sync_state", SyncState.UNCHANGED)
                    put("updated_at", sc.updatedAt)
                })
            }

            db.delete("announcements_draft", null, null)
            for (a in snapshot.announcements) {
                db.insert("announcements_draft", null, ContentValues().apply {
                    put("id", a.id)
                    put("title", a.title)
                    put("body", a.body)
                    put("start_date", a.startDate)
                    put("end_date", a.endDate)
                    put("priority", a.priority)
                    put("sort_order", a.sortOrder)
                    put("is_active", if (a.isActive) 1 else 0)
                    put("display_mode", a.displayMode)
                    put("base_version", a.version)
                    put("sync_state", SyncState.UNCHANGED)
                    put("updated_at", a.updatedAt)
                })
            }

            val existingLocalPaths = getMediaTracked(true).associate { it.data.id to it.localFilePath }
            db.delete("media_draft", null, null)
            for (m in snapshot.mediaAssets) {
                db.insert("media_draft", null, ContentValues().apply {
                    put("id", m.id)
                    put("file_name", m.fileName)
                    put("original_name", m.originalName)
                    put("mime_type", m.mimeType)
                    put("media_type", m.mediaType)
                    put("size_bytes", m.sizeBytes)
                    put("sha256", m.sha256)
                    put("duration_sec", m.durationSec)
                    put("local_file_path", existingLocalPaths[m.id])
                    put("base_version", m.version)
                    put("sync_state", SyncState.UNCHANGED)
                    put("updated_at", m.updatedAt)
                })
            }

            db.delete("playlists_draft", null, null)
            for (pl in snapshot.playlists) {
                db.insert("playlists_draft", null, ContentValues().apply {
                    put("id", pl.id)
                    put("media_id", pl.mediaId)
                    put("sort_order", pl.sortOrder)
                    put("duration_sec", pl.durationSec)
                    put("is_active", if (pl.isActive) 1 else 0)
                    put("display_fit_mode", pl.displayFitMode)
                    put("base_version", pl.version)
                    put("sync_state", SyncState.UNCHANGED)
                    put("updated_at", pl.updatedAt)
                })
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun recordSyncHistory(log: SyncLogDto) {
        writableDatabase.insert("sync_history", null, ContentValues().apply {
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

    fun getSyncHistory(limit: Int = 50): List<SyncLogDto> {
        val list = mutableListOf<SyncLogDto>()
        readableDatabase.rawQuery("SELECT * FROM sync_history ORDER BY timestamp DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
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
}
