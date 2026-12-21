package com.masjiddigital.shared

import kotlinx.serialization.Serializable

@Serializable
data class MosqueSettingsDto(
    val id: String = "default",
    val mosqueName: String = "MASJID AL-JABBAR",
    val mosqueAddress: String = "Prima Agung Sedayu - Yogyakarta",
    val timezone: String = "Asia/Jakarta",
    val latitude: Double = -7.8014,
    val longitude: Double = 110.3647,
    val logoFileName: String? = null,
    val gregorianOffsetDays: Int = 0,
    val hijriOffsetDays: Int = 0,
    val clockCorrectionMinutes: Int = 0,
    val showSeconds: Boolean = false,
    val muadzinMode: Boolean = true,
    val audioMuted: Boolean = true,
    val defaultSlideDurationSec: Int = 10,
    val posterIntervalMinutes: Int = 0,          // 0 = continuous slideshow, >0 = play poster cycle every N minutes
    val slideTransitionStyle: String = "FADE",   // "FADE", "SLIDE_LEFT", "SLIDE_UP", "ZOOM", "FLIP"
    val tickerSpeedPxPerSec: Int = 65,
    val iqomahEnabled: Boolean = true,
    val iqomahMinutes: Int = 10,
    val prayerBreakEnabled: Boolean = true,
    val prayerBreakMinutes: Int = 15,
    val powerSaveEnabled: Boolean = true,
    val powerSaveStartTime: String = "22:00",
    val powerSaveDurationHours: Int = 5,
    val jumatModeEnabled: Boolean = true,
    val jumatKhutbahMinutes: Int = 35,
    val jumatKhatibName: String = "",
    val fadhilahEnabled: Boolean = true,
    val fadhilahLeadMinutes: Int = 15,
    val tarhimEnabled: Boolean = true,
    val tarhimLeadMinutes: Int = 18,
    val cameraDisplayEnabled: Boolean = false,
    val cameraIdIndex: Int = 0,
    val cameraDisplayMode: String = "FULL_SCREEN", // "CENTER_SCREEN", "FULL_SCREEN", "FULL_SCREEN_PURE"
    val cameraZoomPercent: Int = 100,              // 50..200
    val cameraOffsetX: Int = 0,                    // -300..300
    val cameraOffsetY: Int = 0,                    // -300..300
    val cameraRotation: Int = 0,                   // 0, 90, 180, 270
    val cameraMirror: Boolean = false,
    val cameraBrightness: Int = 0,                 // -50..50
    val cameraContrast: Int = 100,                 // 50..200
    val displayTheme: String = "AL_JABBAR", // "AL_JABBAR" or "ROYAL_ANALOG"
    val colorPalette: String = "DEFAULT",   // "DEFAULT", "EMERALD_GOLD", "ROYAL_BLUE", "MAROON_GOLD", "TEAL_DARK"
    val version: Long = 1,
    val createdAt: Long = 0,
    val updatedAt: Long = 0
)

@Serializable
data class PrayerScheduleDto(
    val id: String,              // Stable ID, e.g. "2026-12-24"
    val date: String,            // YYYY-MM-DD
    val imsak: String,           // HH:mm
    val subuh: String,           // HH:mm
    val syuruq: String,          // HH:mm (displayed as "Terbit")
    val dzuhur: String,          // HH:mm
    val ashar: String,           // HH:mm
    val maghrib: String,         // HH:mm
    val isya: String,            // HH:mm
    val version: Long = 1,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deletedAt: Long? = null
)

@Serializable
data class AnnouncementDto(
    val id: String,
    val title: String,
    val body: String,
    val startDate: String? = null,  // YYYY-MM-DD optional
    val endDate: String? = null,    // YYYY-MM-DD optional
    val priority: Int = 1,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val displayMode: String = "TICKER", // "TICKER" or "CARD"
    val version: Long = 1,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deletedAt: Long? = null
)

@Serializable
data class MediaAssetDto(
    val id: String,
    val fileName: String,
    val originalName: String,
    val mimeType: String,
    val mediaType: String,          // "IMAGE" or "VIDEO"
    val sizeBytes: Long,
    val sha256: String,
    val durationSec: Int = 10,
    val version: Long = 1,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deletedAt: Long? = null
)

@Serializable
data class PlaylistItemDto(
    val id: String,
    val mediaId: String,
    val sortOrder: Int,
    val durationSec: Int = 10,
    val isActive: Boolean = true,
    val displayFitMode: String = "CENTER_SCREEN", // "FULL_SCREEN" or "CENTER_SCREEN"
    val version: Long = 1,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deletedAt: Long? = null
)

@Serializable
data class PairingQrPayload(
    val protocolVersion: Int = ProtocolConstants.PROTOCOL_VERSION,
    val deviceId: String,
    val tvName: String,
    val hostIp: String,
    val port: Int = ProtocolConstants.DEFAULT_HTTP_PORT,
    val pairingToken: String,
    val nonce: String,
    val expiresAt: Long,
    val bluetoothAddress: String? = null,
    val bluetoothSupported: Boolean = false,
    val connectionModel: String = ConnectionMethod.HOTSPOT, // "HOTSPOT" (HP Hotspot/LAN) or "TV_HOTSPOT" (TV as Hotspot)
    val hotspotSsid: String? = null,
    val hotspotPassword: String? = null,
    val pairingCode: String = ""
)

@Serializable
data class PairRequestBody(
    val pairingToken: String,
    val nonce: String,
    val adminDeviceId: String,
    val adminDeviceName: String,
    val connectionMethod: String
)

@Serializable
data class PairRequestResponse(
    val sessionId: String,
    val verificationCode: String,
    val status: String, // PENDING, APPROVED, REJECTED, EXPIRED
    val message: String = ""
)

@Serializable
data class PairStatusResponse(
    val sessionId: String,
    val status: String, // PENDING, APPROVED, REJECTED, EXPIRED
    val sessionToken: String? = null,
    val expiresAt: Long? = null,
    val tvName: String = "",
    val deviceId: String = ""
)

@Serializable
data class DeviceHealthResponse(
    val deviceId: String,
    val tvName: String,
    val protocolVersion: Int,
    val storageFreeBytes: Long,
    val storageTotalBytes: Long,
    val bluetoothSupported: Boolean,
    val currentSyncVersion: Long,
    val serverTimeMs: Long
)

@Serializable
data class SyncItemMeta(
    val id: String,
    val version: Long,
    val updatedAt: Long,
    val sha256: String? = null,
    val deleted: Boolean = false
)

@Serializable
data class SyncManifestResponse(
    val tvDeviceId: String,
    val globalSyncVersion: Long,
    val storageFreeBytes: Long,
    val settingsVersion: Long,
    val schedules: List<SyncItemMeta> = emptyList(),
    val announcements: List<SyncItemMeta> = emptyList(),
    val mediaAssets: List<SyncItemMeta> = emptyList(),
    val playlists: List<SyncItemMeta> = emptyList()
)

@Serializable
data class SyncSnapshotResponse(
    val globalSyncVersion: Long,
    val settings: MosqueSettingsDto,
    val schedules: List<PrayerScheduleDto>,
    val announcements: List<AnnouncementDto>,
    val mediaAssets: List<MediaAssetDto>,
    val playlists: List<PlaylistItemDto>
)

@Serializable
data class EntityChangeEnvelope<T>(
    val operation: String,      // CREATE, UPDATE, DELETE
    val id: String,
    val baseVersion: Long,
    val payload: T? = null
)

@Serializable
data class SyncStageDataRequest(
    val syncBatchId: String,
    val adminDeviceId: String,
    val adminDeviceName: String,
    val connectionMethod: String,
    val settingsChange: EntityChangeEnvelope<MosqueSettingsDto>? = null,
    val scheduleChanges: List<EntityChangeEnvelope<PrayerScheduleDto>> = emptyList(),
    val announcementChanges: List<EntityChangeEnvelope<AnnouncementDto>> = emptyList(),
    val mediaChanges: List<EntityChangeEnvelope<MediaAssetDto>> = emptyList(),
    val playlistChanges: List<EntityChangeEnvelope<PlaylistItemDto>> = emptyList()
)

@Serializable
data class ConflictItem(
    val entityType: String,
    val id: String,
    val expectedBaseVersion: Long,
    val serverVersion: Long,
    val reason: String
)

@Serializable
data class SyncStageResponse(
    val ok: Boolean,
    val syncBatchId: String,
    val requiredMediaIds: List<String> = emptyList(),
    val conflicts: List<ConflictItem> = emptyList(),
    val errors: List<String> = emptyList()
)

@Serializable
data class MediaStageResponse(
    val ok: Boolean,
    val mediaId: String,
    val sha256Verified: Boolean,
    val sizeBytes: Long,
    val error: String? = null
)

@Serializable
data class SyncCommitRequest(
    val syncBatchId: String
)

@Serializable
data class SyncCommitResponse(
    val ok: Boolean,
    val newGlobalSyncVersion: Long = 0,
    val createdCount: Int = 0,
    val updatedCount: Int = 0,
    val deletedCount: Int = 0,
    val conflicts: List<ConflictItem> = emptyList(),
    val errors: List<String> = emptyList(),
    val durationMs: Long = 0
)

@Serializable
data class SyncLogDto(
    val id: Long = 0,
    val timestamp: Long,
    val adminDeviceName: String,
    val connectionMethod: String,
    val createdCount: Int,
    val updatedCount: Int,
    val deletedCount: Int,
    val status: String, // SUCCESS, FAILED, PARTIAL, CONFLICT
    val durationMs: Long,
    val errorMessage: String? = null
)

@Serializable
data class DisplayStatePayload(
    val settings: MosqueSettingsDto,
    val todaySchedule: PrayerScheduleDto?,
    val tomorrowSchedule: PrayerScheduleDto?,
    val announcements: List<AnnouncementDto>,
    val playlistMedia: List<DisplayMediaItem>,
    val logoUrl: String? = null,
    val clockOffsetMs: Long = 0L,
    val syncStatusText: String? = null,
    val mediaBaseUrl: String = ""
)

@Serializable
data class TimeSyncRequest(
    val phoneTimeMs: Long,
    val timezone: String = "Asia/Jakarta"
)

@Serializable
data class TimeSyncResponse(
    val ok: Boolean,
    val appliedOffsetMs: Long = 0L,
    val message: String = ""
)

@Serializable
data class BluetoothRpcRequest(
    val action: String, // "health", "pair_request", "pair_status", "manifest", "snapshot", "stage_data", "commit", "abort"
    val bearerToken: String? = null,
    val sessionId: String? = null,
    val payloadJson: String? = null
)

@Serializable
data class BluetoothRpcResponse(
    val statusCode: Int,
    val bodyJson: String
)

@Serializable
data class DisplayMediaItem(
    val id: String,
    val url: String,
    val mediaType: String,
    val durationSec: Int,
    val title: String = "",
    val displayFitMode: String = "CENTER_SCREEN"
)
