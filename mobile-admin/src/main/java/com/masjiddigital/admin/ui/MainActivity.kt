package com.masjiddigital.admin.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.masjiddigital.admin.data.AdminLocalStore
import com.masjiddigital.admin.data.ConnectedTvSession
import com.masjiddigital.admin.network.BluetoothSyncClient
import com.masjiddigital.admin.network.PairedBtDevice
import com.masjiddigital.admin.network.TvApiClient
import com.masjiddigital.admin.network.WifiAutoConnectHelper
import com.masjiddigital.admin.sync.IncrementalSyncEngine
import com.masjiddigital.admin.sync.SyncOutcome
import com.masjiddigital.admin.sync.SyncProgress
import com.masjiddigital.shared.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val json = Json { ignoreUnknownKeys = true }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val store = AdminLocalStore(this)
        val api = TvApiClient(this)
        val btClient = BluetoothSyncClient(this)
        val wifiAutoConnect = WifiAutoConnectHelper(this)
        val syncEngine = IncrementalSyncEngine(store, api, btClient)

        setContent {
            MasjidAdminTheme {
                MasjidAdminApp(
                    store = store,
                    api = api,
                    btClient = btClient,
                    wifiAutoConnect = wifiAutoConnect,
                    syncEngine = syncEngine,
                    json = json,
                    onToast = { msg -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show() },
                    onOpenBluetoothSettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                    },
                    readCsvUri = { uri ->
                        contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    },
                    importMediaUri = { uri -> copyMediaFromUri(uri, store) }
                )
            }
        }
    }

    private fun copyMediaFromUri(uri: Uri, store: AdminLocalStore): Result<Pair<MediaAssetDto, String>> = runCatching {
        val mimeType = contentResolver.getType(uri) ?: "image/jpeg"
        var displayName = "media_${System.currentTimeMillis()}"
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && idx >= 0) displayName = c.getString(idx)
        }

        val ext = ValidationUtils.getExtension(displayName).ifBlank {
            when (mimeType) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                "video/mp4" -> "mp4"
                else -> "jpg"
            }
        }
        val mediaId = "med_${UUID.randomUUID().toString().take(8)}"
        val safeFileName = "${mediaId}.$ext"
        val destFile = File(store.localMediaDir, safeFileName)

        contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output -> input.copyTo(output) }
        } ?: error("Gagal membaca file media.")

        val sizeBytes = destFile.length()
        val (allowed, reason) = ValidationUtils.isAllowedMedia(safeFileName, mimeType, sizeBytes)
        if (!allowed) {
            destFile.delete()
            error(reason ?: "Format atau ukuran file tidak didukung.")
        }

        val sha = FileInputStream(destFile).use { ValidationUtils.sha256(it) }
        val mediaType = if (mimeType.startsWith("video/")) "VIDEO" else "IMAGE"
        val now = System.currentTimeMillis()
        val dto = MediaAssetDto(
            id = mediaId,
            fileName = safeFileName,
            originalName = displayName,
            mimeType = mimeType,
            mediaType = mediaType,
            sizeBytes = sizeBytes,
            sha256 = sha,
            durationSec = if (mediaType == "VIDEO") 30 else 10,
            createdAt = now,
            updatedAt = now
        )
        dto to destFile.absolutePath
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MasjidAdminApp(
    store: AdminLocalStore,
    api: TvApiClient,
    btClient: BluetoothSyncClient,
    wifiAutoConnect: WifiAutoConnectHelper,
    syncEngine: IncrementalSyncEngine,
    json: Json,
    onToast: (String) -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    readCsvUri: (Uri) -> String,
    importMediaUri: (Uri) -> Result<Pair<MediaAssetDto, String>>
) {
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var session by remember(refreshTick) { mutableStateOf(store.getSession()) }
    var syncProgress by remember { mutableStateOf<SyncProgress?>(null) }
    var lastMessage by remember { mutableStateOf<String?>(null) }
    var conflicts by remember { mutableStateOf<List<ConflictItem>>(emptyList()) }
    var pendingVerificationCode by remember { mutableStateOf<String?>(null) }
    var tvFreeStorageMb by remember { mutableStateOf<Long?>(null) }

    val summary = remember(refreshTick) { store.getPendingChangeSummary() }
    val schedules = remember(refreshTick) { store.getSchedulesTracked() }
    val announcements = remember(refreshTick) { store.getAnnouncementsTracked() }
    val mediaList = remember(refreshTick) { store.getMediaTracked() }
    val playlists = remember(refreshTick) { store.getPlaylistsTracked() }
    val settings = remember(refreshTick) { store.getSettingsTracked().data }
    val syncHistory = remember(refreshTick) { store.getSyncHistory() }
    val detectedMethod = remember(refreshTick) { api.detectActiveConnectionMethod() }

    fun triggerRefresh() { refreshTick++ }

    fun handleQrJson(rawJson: String) {
        scope.launch {
            try {
                val payload = json.decodeFromString<PairingQrPayload>(rawJson)
                // Do NOT reject QR using phone clock (offline TV Box clock may differ before time sync).
                // TV Box validates QR expiration against its own clock in handlePairRequest.

                // Model 2: Auto-connect to TV Box Hotspot if QR contains TV Hotspot credentials
                var targetHostIp = payload.hostIp
                val method = if (payload.connectionModel == ConnectionMethod.TV_HOTSPOT && !payload.hotspotSsid.isNullOrBlank()) {
                    lastMessage = "Menyambungkan otomatis ke Hotspot TV (${payload.hotspotSsid})..."
                    val connRes = wifiAutoConnect.connectToTvHotspot(
                        ssid = payload.hotspotSsid!!,
                        password = payload.hotspotPassword.orEmpty()
                    )
                    if (connRes.isFailure) {
                        val msg = connRes.exceptionOrNull()?.message ?: "Gagal auto-connect ke Hotspot TV."
                        lastMessage = msg
                        onToast(msg)
                        return@launch
                    }
                    val discoveredGw = connRes.getOrNull()
                    delay(1200)
                    // Prefer QR hostIp if reachable, else automatically fall back to TV Hotspot DHCP gateway IP!
                    if (api.checkHealth(targetHostIp, payload.port).isFailure && !discoveredGw.isNullOrBlank() && discoveredGw != targetHostIp) {
                        targetHostIp = discoveredGw
                    }
                    ConnectionMethod.TV_HOTSPOT
                } else {
                    api.detectActiveConnectionMethod()
                }

                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
                lastMessage = "Menghubungi ${payload.tvName} ($targetHostIp:${payload.port})..."

                var health = api.checkHealth(targetHostIp, payload.port).getOrNull()
                if (health == null && method == ConnectionMethod.TV_HOTSPOT) {
                    delay(1000)
                    health = api.checkHealth(targetHostIp, payload.port).getOrNull()
                }
                if (health != null) {
                    tvFreeStorageMb = health.storageFreeBytes / (1024 * 1024)
                }

                val reqResp = api.requestPairing(
                    targetHostIp,
                    payload.port,
                    PairRequestBody(
                        pairingToken = payload.pairingToken,
                        nonce = payload.nonce,
                        adminDeviceId = store.adminDeviceId,
                        adminDeviceName = deviceName,
                        connectionMethod = method
                    )
                ).getOrElse { err ->
                    lastMessage = "Gagal menghubungi $targetHostIp:${payload.port} — ${err.message}"
                    onToast(err.message ?: "Gagal menghubungi TV Box.")
                    return@launch
                }

                if (reqResp.status != "PENDING") {
                    lastMessage = reqResp.message
                    onToast(reqResp.message)
                    return@launch
                }

                pendingVerificationCode = reqResp.verificationCode
                lastMessage = "Menunggu persetujuan di layar TV..."

                // Poll up to 60 seconds for mandatory TV approval
                repeat(40) {
                    delay(1500)
                    val status = api.pollPairStatus(targetHostIp, payload.port, reqResp.sessionId).getOrNull()
                    if (status != null) {
                        when (status.status) {
                            "APPROVED" -> {
                                pendingVerificationCode = null
                                val newSession = ConnectedTvSession(
                                    deviceId = payload.deviceId,
                                    tvName = payload.tvName,
                                    hostIp = targetHostIp,
                                    port = payload.port,
                                    sessionToken = status.sessionToken.orEmpty(),
                                    tokenExpiresAt = status.expiresAt ?: (System.currentTimeMillis() + ProtocolConstants.SESSION_TOKEN_TTL_MS),
                                    connectionMethod = method,
                                    bluetoothSupported = payload.bluetoothSupported
                                )
                                store.saveSession(newSession)
                                session = newSession
                                lastMessage = "Berhasil terhubung ke ${payload.tvName}!"
                                onToast("Koneksi disetujui oleh TV!")
                                triggerRefresh()
                                return@launch
                            }
                            "REJECTED" -> {
                                pendingVerificationCode = null
                                lastMessage = "Permintaan koneksi ditolak di layar TV."
                                onToast("Koneksi ditolak di TV.")
                                return@launch
                            }
                            "EXPIRED" -> {
                                pendingVerificationCode = null
                                lastMessage = "Waktu persetujuan habis. Scan QR ulang."
                                return@launch
                            }
                        }
                    }
                }
                pendingVerificationCode = null
                lastMessage = "Batas waktu persetujuan TV habis."
            } catch (e: Exception) {
                pendingVerificationCode = null
                lastMessage = "QR tidak valid: ${e.message}"
                onToast("QR tidak valid.")
            }
        }
    }

    fun handleShortCodePair(hostIp: String, pairingCode: String) {
        scope.launch {
            val port = ProtocolConstants.DEFAULT_HTTP_PORT
            val method = api.detectActiveConnectionMethod()
            val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
            lastMessage = "Menghubungi TV ($hostIp) dengan kode $pairingCode..."

            val health = api.checkHealth(hostIp, port).getOrNull()
            if (health != null) {
                tvFreeStorageMb = health.storageFreeBytes / (1024 * 1024)
            }
            val tvName = health?.tvName ?: "TV Masjid"
            val tvDeviceId = health?.deviceId ?: hostIp

            val reqResp = api.requestPairing(
                hostIp,
                port,
                PairRequestBody(
                    pairingToken = "CODE:$pairingCode",
                    nonce = "",
                    adminDeviceId = store.adminDeviceId,
                    adminDeviceName = deviceName,
                    connectionMethod = method
                )
            ).getOrElse { err ->
                lastMessage = err.message
                onToast(err.message ?: "Gagal menghubungi TV Box.")
                return@launch
            }

            if (reqResp.status != "PENDING") {
                lastMessage = reqResp.message
                onToast(reqResp.message)
                return@launch
            }

            pendingVerificationCode = reqResp.verificationCode
            lastMessage = "Menunggu persetujuan di layar TV..."
            repeat(40) {
                delay(1500)
                val status = api.pollPairStatus(hostIp, port, reqResp.sessionId).getOrNull()
                if (status != null) {
                    when (status.status) {
                        "APPROVED" -> {
                            pendingVerificationCode = null
                            val newSession = ConnectedTvSession(
                                deviceId = tvDeviceId,
                                tvName = tvName,
                                hostIp = hostIp,
                                port = port,
                                sessionToken = status.sessionToken.orEmpty(),
                                tokenExpiresAt = status.expiresAt ?: (System.currentTimeMillis() + ProtocolConstants.SESSION_TOKEN_TTL_MS),
                                connectionMethod = method,
                                bluetoothSupported = health?.bluetoothSupported ?: false
                            )
                            store.saveSession(newSession)
                            session = newSession
                            lastMessage = "Berhasil terhubung ke $tvName!"
                            onToast("Koneksi disetujui oleh TV!")
                            triggerRefresh()
                            return@launch
                        }
                        "REJECTED" -> {
                            pendingVerificationCode = null
                            lastMessage = "Permintaan koneksi ditolak di layar TV."
                            return@launch
                        }
                        "EXPIRED" -> {
                            pendingVerificationCode = null
                            lastMessage = "Waktu persetujuan habis."
                            return@launch
                        }
                    }
                }
            }
            pendingVerificationCode = null
            lastMessage = "Batas waktu persetujuan TV habis."
        }
    }

    val btPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onToast("Izin Bluetooth diperbarui. Tekan tombol BT TV kembali.")
    }

    fun handleBluetoothConnect(device: PairedBtDevice) {
        scope.launch {
            val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
            lastMessage = "Menghubungi ${device.name} via Bluetooth..."
            val reqResp = btClient.requestPairing(
                device.address,
                PairRequestBody(
                    pairingToken = "BLUETOOTH",
                    nonce = "",
                    adminDeviceId = store.adminDeviceId,
                    adminDeviceName = deviceName,
                    connectionMethod = ConnectionMethod.BLUETOOTH
                )
            ).getOrElse { err ->
                lastMessage = err.message
                onToast(err.message ?: "Gagal menghubungkan Bluetooth ke TV.")
                return@launch
            }

            pendingVerificationCode = reqResp.verificationCode
            lastMessage = "Menunggu persetujuan koneksi Bluetooth di layar TV..."
            repeat(40) {
                delay(1500)
                val status = btClient.pollPairStatus(device.address, reqResp.sessionId).getOrNull()
                if (status != null) {
                    when (status.status) {
                        "APPROVED" -> {
                            pendingVerificationCode = null
                            val newSession = ConnectedTvSession(
                                deviceId = status.deviceId.ifBlank { device.address },
                                tvName = status.tvName.ifBlank { device.name },
                                hostIp = "",
                                port = ProtocolConstants.DEFAULT_HTTP_PORT,
                                sessionToken = status.sessionToken.orEmpty(),
                                tokenExpiresAt = status.expiresAt ?: (System.currentTimeMillis() + ProtocolConstants.SESSION_TOKEN_TTL_MS),
                                connectionMethod = ConnectionMethod.BLUETOOTH,
                                bluetoothSupported = true,
                                bluetoothAddress = device.address
                            )
                            store.saveSession(newSession)
                            session = newSession
                            lastMessage = "Terhubung via Bluetooth ke ${newSession.tvName}!"
                            onToast("Koneksi Bluetooth disetujui oleh TV!")
                            triggerRefresh()
                            return@launch
                        }
                        "REJECTED" -> {
                            pendingVerificationCode = null
                            lastMessage = "Koneksi Bluetooth ditolak di TV."
                            return@launch
                        }
                        "EXPIRED" -> {
                            pendingVerificationCode = null
                            lastMessage = "Waktu persetujuan Bluetooth habis."
                            return@launch
                        }
                    }
                }
            }
            pendingVerificationCode = null
            lastMessage = "Batas waktu persetujuan TV habis."
        }
    }

    val qrScannerLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        if (!result.contents.isNullOrBlank()) {
            handleQrJson(result.contents)
        }
    }

    val csvPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val csvText = readCsvUri(uri)
            val parsed = ValidationUtils.parsePrayerScheduleCsv(csvText)
            parsed.schedules.forEach { store.upsertScheduleLocal(it) }
            triggerRefresh()
            val msg = "Diimpor: ${parsed.schedules.size} jadwal." +
                if (parsed.errors.isNotEmpty()) " (${parsed.errors.size} baris bermasalah)" else ""
            onToast(msg)
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importMediaUri(uri).onSuccess { (dto, localPath) ->
                store.addMediaAndPlaylistLocal(dto, localPath)
                triggerRefresh()
                onToast("Media ditambahkan ke playlist: ${dto.originalName}")
            }.onFailure { err ->
                onToast(err.message ?: "Gagal menambahkan media.")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Masjid Digital Admin") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldPrimary,
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Beranda") })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.Schedule, null) }, label = { Text("Jadwal") })
                NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Default.Campaign, null) }, label = { Text("Info") })
                NavigationBarItem(selected = selectedTab == 3, onClick = { selectedTab = 3 }, icon = { Icon(Icons.Default.PermMedia, null) }, label = { Text("Media") })
                NavigationBarItem(selected = selectedTab == 4, onClick = { selectedTab = 4 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Atur") })
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> HomeSyncScreen(
                    session = session,
                    detectedMethod = detectedMethod,
                    summary = summary,
                    syncProgress = syncProgress,
                    lastMessage = lastMessage,
                    conflicts = conflicts,
                    pendingVerificationCode = pendingVerificationCode,
                    tvFreeStorageMb = tvFreeStorageMb,
                    syncHistory = syncHistory,
                    onScanQr = {
                        val opts = ScanOptions().apply {
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("Arahkan kamera ke QR di layar TV Masjid")
                            setBeepEnabled(true)
                        }
                        qrScannerLauncher.launch(opts)
                    },
                    onManualPair = { handleQrJson(it) },
                    onShortCodePair = { ip, code -> handleShortCodePair(ip, code) },
                    onLoadPairedBluetooth = {
                        if (!btClient.hasPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            btPermissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
                            emptyList()
                        } else {
                            btClient.getPairedDevices()
                        }
                    },
                    onConnectBluetooth = { dev -> handleBluetoothConnect(dev) },
                    onOpenBluetoothSettings = onOpenBluetoothSettings,
                    onSyncNow = {
                        scope.launch {
                            conflicts = emptyList()
                            val outcome = syncEngine.runIncrementalSync(preferPhoneLatest = false) { prog -> syncProgress = prog }
                            syncProgress = null
                            when (outcome) {
                                is SyncOutcome.Success -> {
                                    lastMessage = "Berhasil! +${outcome.response.createdCount} baru, ~${outcome.response.updatedCount} diubah, -${outcome.response.deletedCount} dihapus."
                                    onToast("TV berhasil diperbarui!")
                                }
                                is SyncOutcome.Conflict -> {
                                    conflicts = outcome.conflicts
                                    lastMessage = "Terjadi konflik data. Pilih Pakai Versi TV atau Pakai Versi HP."
                                }
                                is SyncOutcome.AuthExpired -> {
                                    lastMessage = outcome.message
                                    onToast(outcome.message)
                                }
                                is SyncOutcome.Failure -> {
                                    lastMessage = outcome.message
                                    onToast(outcome.message)
                                }
                                SyncOutcome.NoChanges -> {
                                    lastMessage = "Tidak ada perubahan untuk disinkronkan."
                                }
                            }
                            triggerRefresh()
                        }
                    },
                    onSyncPhoneLatestToTv = {
                        scope.launch {
                            conflicts = emptyList()
                            val outcome = syncEngine.runIncrementalSync(preferPhoneLatest = true) { prog -> syncProgress = prog }
                            syncProgress = null
                            when (outcome) {
                                is SyncOutcome.Success -> {
                                    lastMessage = "Versi terakhir HP berhasil dikirim ke TV! (+${outcome.response.createdCount} baru, ~${outcome.response.updatedCount} diubah, -${outcome.response.deletedCount} dihapus)"
                                    onToast("TV diperbarui dengan versi terakhir HP!")
                                }
                                is SyncOutcome.Conflict -> {
                                    conflicts = outcome.conflicts
                                    lastMessage = "Masih terdapat konflik data."
                                }
                                is SyncOutcome.AuthExpired -> {
                                    lastMessage = outcome.message
                                    onToast(outcome.message)
                                }
                                is SyncOutcome.Failure -> {
                                    lastMessage = outcome.message
                                    onToast(outcome.message)
                                }
                                SyncOutcome.NoChanges -> {
                                    lastMessage = "Data HP dan TV sudah sama."
                                }
                            }
                            triggerRefresh()
                        }
                    },
                    onSyncTimeWithPhone = {
                        scope.launch {
                            val nowDisplay = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                            syncEngine.syncTimeWithPhone().onSuccess {
                                lastMessage = "Jam TV berhasil disinkronkan dengan jam HP ($nowDisplay)!"
                                onToast("Waktu TV disinkronkan ke $nowDisplay!")
                            }.onFailure { err ->
                                lastMessage = err.message
                                onToast(err.message ?: "Gagal menyinkronkan waktu TV.")
                            }
                        }
                    },
                    onReloadFromTv = {
                        scope.launch {
                            syncEngine.pullSnapshotFromTv().onSuccess {
                                conflicts = emptyList()
                                lastMessage = "Versi terakhir TV berhasil disinkronkan ke HP (v${it.globalSyncVersion})."
                                onToast("HP diperbarui dengan versi terakhir TV!")
                                triggerRefresh()
                            }.onFailure {
                                lastMessage = it.message
                                onToast(it.message ?: "Gagal memuat data TV.")
                            }
                        }
                    }
                )

                1 -> ScheduleScreen(
                    schedules = schedules,
                    defaultLat = settings.latitude,
                    defaultLng = settings.longitude,
                    defaultTimezone = settings.timezone,
                    onSaveSchedule = { store.upsertScheduleLocal(it); triggerRefresh() },
                    onGenerateFromCoordinates = { lat, lng, tzOffset ->
                        val generated = PrayerTimeCalculator.generateSchedules(lat, lng, tzOffset, daysCount = 30)
                        store.saveSettingsLocal(settings.copy(latitude = lat, longitude = lng))
                        generated.forEach { store.upsertScheduleLocal(it) }
                        triggerRefresh()
                        onToast("Berhasil generate ${generated.size} hari jadwal dari koordinat! Tekan Sinkronkan di Beranda.")
                    },
                    onDeleteSchedule = { store.deleteScheduleLocal(it); triggerRefresh() },
                    onPickCsvFile = { csvPickerLauncher.launch(arrayOf("text/*", "application/csv", "*/*")) }
                )

                2 -> AnnouncementScreen(
                    announcements = announcements,
                    onSave = { store.upsertAnnouncementLocal(it); triggerRefresh() },
                    onDelete = { store.deleteAnnouncementLocal(it); triggerRefresh() }
                )

                3 -> MediaPlaylistScreen(
                    mediaList = mediaList,
                    playlists = playlists,
                    onPickMediaFile = { mediaPickerLauncher.launch(arrayOf("image/*", "video/mp4")) },
                    onUpdatePlaylist = { store.updatePlaylistItemLocal(it); triggerRefresh() },
                    onDeleteMedia = { store.deleteMediaAndPlaylistLocal(it); triggerRefresh() }
                )

                4 -> SettingsScreen(
                    settings = settings,
                    onSave = {
                        store.saveSettingsLocal(it)
                        triggerRefresh()
                        onToast("Pengaturan disimpan. Tekan Sinkronkan di Beranda.")
                    }
                )
            }
        }
    }
}
