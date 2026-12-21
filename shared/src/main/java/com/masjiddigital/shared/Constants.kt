package com.masjiddigital.shared

object ProtocolConstants {
    const val PROTOCOL_VERSION = 1
    const val DEFAULT_HTTP_PORT = 8765
    const val NSD_SERVICE_TYPE = "_masjiddigital._tcp."
    const val BLUETOOTH_SPP_UUID = "6f9b4c10-7d2e-4f8a-9b31-2a8e5c4d1901"

    // Token & pairing lifetimes
    const val PAIRING_QR_TTL_MS = 5 * 60 * 1000L       // 5 minutes
    const val SESSION_TOKEN_TTL_MS = 30 * 60 * 1000L   // 30 minutes
    const val APPROVAL_TIMEOUT_MS = 60 * 1000L         // 60 seconds

    // Media constraints
    const val MAX_IMAGE_SIZE_BYTES = 15L * 1024 * 1024 // 15 MB
    const val MAX_VIDEO_SIZE_BYTES = 150L * 1024 * 1024 // 150 MB
    const val LOW_STORAGE_WARNING_BYTES = 200L * 1024 * 1024 // 200 MB

    val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp")
    val ALLOWED_VIDEO_MIMES = setOf("video/mp4")
    val ALLOWED_MIMES = ALLOWED_IMAGE_MIMES + ALLOWED_VIDEO_MIMES

    val ALLOWED_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "mp4")

    const val ENTITY_SETTINGS = "mosque_settings"
    const val ENTITY_PRAYER_SCHEDULES = "prayer_schedules"
    const val ENTITY_ANNOUNCEMENTS = "announcements"
    const val ENTITY_MEDIA_ASSETS = "media_assets"
    const val ENTITY_PLAYLISTS = "playlists"
}

object ConnectionMethod {
    const val WIFI_LAN = "WIFI_LAN"
    const val HOTSPOT = "HOTSPOT"
    const val TV_HOTSPOT = "TV_HOTSPOT"
    const val BLUETOOTH = "BLUETOOTH"

    fun label(method: String): String = when (method) {
        WIFI_LAN -> "Wi-Fi Router Lokal"
        HOTSPOT -> "Hotspot HP"
        TV_HOTSPOT -> "Hotspot TV Box"
        BLUETOOTH -> "Bluetooth (Fallback)"
        else -> method
    }
}

object SyncState {
    const val UNCHANGED = "UNCHANGED"
    const val CREATED = "CREATED"
    const val UPDATED = "UPDATED"
    const val DELETED = "DELETED"
}

object AppSupportInfo {
    const val TV_ADMIN_PIN = "369"
    const val COPYRIGHT_TEXT = "© adhe.weliington"
    const val DEVELOPER_HANDLE = "adhe.weliington"
    const val SUPPORT_WHATSAPP_DISPLAY = "0899 0615 120"
    const val SUPPORT_WHATSAPP_URL = "https://wa.me/628990615120?text=Halo%20Admin%20Masjid%20Digital%2C%20saya%20ingin%20support%2Fdonasi%20pengembangan%20sistem."
    const val SUPPORT_EMAIL = "adhe.bosqu@gmail.com"
}
