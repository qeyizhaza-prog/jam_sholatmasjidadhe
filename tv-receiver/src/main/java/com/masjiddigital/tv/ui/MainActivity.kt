package com.masjiddigital.tv.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.masjiddigital.shared.AppSupportInfo
import com.masjiddigital.shared.ConnectionMethod
import com.masjiddigital.shared.MediaAssetDto
import com.masjiddigital.shared.ProtocolConstants
import com.masjiddigital.shared.TimeSyncRequest
import com.masjiddigital.shared.TimeSyncResponse
import com.masjiddigital.shared.ValidationUtils
import com.masjiddigital.tv.R
import com.masjiddigital.tv.data.MasjidDatabaseHelper
import com.masjiddigital.tv.network.BluetoothSyncServer
import com.masjiddigital.tv.network.LocalHttpServer
import com.masjiddigital.tv.network.NetworkUtils
import com.masjiddigital.tv.network.NsdDiscoveryHelper
import com.masjiddigital.tv.network.TvHotspotManager
import com.masjiddigital.tv.network.TvHotspotState
import com.masjiddigital.tv.pairing.PairingSessionManager
import com.masjiddigital.tv.pairing.PendingApprovalRequest
import com.masjiddigital.tv.sync.SyncStagingManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private lateinit var dbHelper: MasjidDatabaseHelper
    private lateinit var stagingManager: SyncStagingManager
    private lateinit var pairingManager: PairingSessionManager
    private lateinit var httpServer: LocalHttpServer
    private lateinit var bluetoothServer: BluetoothSyncServer
    private lateinit var nsdHelper: NsdDiscoveryHelper
    private lateinit var tvHotspotManager: TvHotspotManager

    private lateinit var rootLayout: FrameLayout
    private lateinit var cameraContainer: FrameLayout
    private lateinit var cameraController: TvCameraPreviewController
    private lateinit var webView: WebView
    private var qrOverlay: View? = null
    private var approvalOverlay: View? = null
    private var adminPanelOverlay: View? = null
    private var activeAdminPanel: TvAdminPanelOverlay? = null
    private var lastAdminUnlockedMs: Long = 0L
    private var onPosterPickedCallback: (() -> Unit)? = null
    private var onLogoPickedCallback: (() -> Unit)? = null
    private var pendingHotspotCallback: ((TvHotspotState) -> Unit)? = null
    private var soundPool: SoundPool? = null
    private var soundBeepShortId: Int = 0
    private var soundBeepFinalId: Int = 0
    private var tarhimPlayer: MediaPlayer? = null
    @Volatile private var currentSyncStatus: String? = null

    private val posterPickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            importPosterFromUri(uri)
        }
    }

    private val logoPickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            importLogoFromUri(uri)
        }
    }

    private val hotspotPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val granted = results.values.any { it }
        if (granted) {
            tvHotspotManager.startTvHotspot { state ->
                runOnUiThread { pendingHotspotCallback?.invoke(state) }
            }
        } else {
            pendingHotspotCallback?.invoke(
                TvHotspotState(false, errorMessage = "Izin ditolak. Berikan izin Wi-Fi/Lokasi agar TV bisa menjadi Hotspot.")
            )
        }
    }

    private val btPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.any { it }) {
            bluetoothServer.startIfAvailable()
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            applyCameraDisplayState()
        } else {
            Toast.makeText(this, "Izin Kamera ditolak. Berikan izin Kamera agar Display Camera dapat tampil.", Toast.LENGTH_LONG).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enterFullscreen()

        dbHelper = MasjidDatabaseHelper(this)
        nsdHelper = NsdDiscoveryHelper(this)
        tvHotspotManager = TvHotspotManager(this)
        initBeepAudio()

        stagingManager = SyncStagingManager(
            context = this,
            dbHelper = dbHelper,
            onCommitSuccess = {
                runOnUiThread {
                    applyCameraDisplayState()
                    webView.evaluateJavascript("window.onMasjidDataUpdated && window.onMasjidDataUpdated();", null)
                }
            }
        )

        seedDefaultSliderMediaIfEmpty()

        pairingManager = PairingSessionManager(
            context = this,
            dbHelper = dbHelper,
            onApprovalRequested = { request ->
                runOnUiThread { showApprovalDialog(request) }
            }
        )

        val syncActivityUpdater: (String?) -> Unit = { statusText ->
            currentSyncStatus = statusText
            runOnUiThread {
                val escaped = statusText?.replace("'", "\\'") ?: ""
                val jsArg = if (statusText == null) "null" else "'$escaped'"
                webView.evaluateJavascript("window.onMasjidSyncStatus && window.onMasjidSyncStatus($jsArg);", null)
            }
        }

        val handleTimeSync: (TimeSyncRequest) -> TimeSyncResponse = { req ->
            val deltaMs = req.phoneTimeMs - System.currentTimeMillis()
            val syncedFmt = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date(req.phoneTimeMs))
            getSharedPreferences("masjid_tv_clock", MODE_PRIVATE)
                .edit()
                .putLong("clock_offset_ms", deltaMs)
                .putString("last_time_sync_label", "Mengikuti Jam HP Admin ($syncedFmt)")
                .apply()
            // Reset manual clockCorrectionMinutes so TV follows Phone Admin clock accurately
            val cur = dbHelper.getSettings()
            if (cur.clockCorrectionMinutes != 0 || cur.timezone != req.timezone) {
                dbHelper.saveSettingsDirect(cur.copy(clockCorrectionMinutes = 0, timezone = req.timezone.ifBlank { cur.timezone }))
            }
            runOnUiThread {
                webView.evaluateJavascript("window.onMasjidDataUpdated && window.onMasjidDataUpdated();", null)
                Toast.makeText(this, "Waktu aplikasi TV kini mengikuti jam HP Admin ($syncedFmt)!", Toast.LENGTH_SHORT).show()
            }
            TimeSyncResponse(ok = true, appliedOffsetMs = deltaMs, message = "Waktu aplikasi TV mengikuti jam HP Admin ($syncedFmt).")
        }

        bluetoothServer = BluetoothSyncServer(
            context = this,
            dbHelper = dbHelper,
            pairingManager = pairingManager,
            stagingManager = stagingManager,
            onSyncTime = handleTimeSync,
            onSyncActivity = syncActivityUpdater
        )

        httpServer = LocalHttpServer(
            port = ProtocolConstants.DEFAULT_HTTP_PORT,
            dbHelper = dbHelper,
            pairingManager = pairingManager,
            stagingManager = stagingManager,
            isBluetoothSupported = { bluetoothServer.isSupported() },
            onSyncTime = handleTimeSync,
            onSyncActivity = syncActivityUpdater
        )

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // Layer 1 (Bottom): Native Camera2 Preview Container for Live Camera Output Poster
        cameraContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        cameraController = TvCameraPreviewController(this, cameraContainer)
        rootLayout.addView(
            cameraContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            setBackgroundColor(Color.BLACK)
            webViewClient = WebViewClient()
            addJavascriptInterface(WebViewBridge(), "MasjidBridge")
            loadUrl("file:///android_asset/display/index.html")
        }

        rootLayout.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Subtle invisible/long-press corner trigger for touchscreen or mouse testing (opens QR Pairing overlay)
        val cornerTrigger = View(this).apply {
            setOnClickListener { showQrPairingOverlay() }
        }
        rootLayout.addView(
            cornerTrigger,
            FrameLayout.LayoutParams(90, 90, Gravity.TOP or Gravity.END)
        )

        setContentView(rootLayout)
        applyCameraDisplayState()

        httpServer.start()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            btPermissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
        } else {
            bluetoothServer.startIfAvailable()
        }
        nsdHelper.registerService(pairingManager.tvName, ProtocolConstants.DEFAULT_HTTP_PORT)
    }

    override fun onResume() {
        super.onResume()
        applyCameraDisplayState()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraController.stop()
        try { soundPool?.release() } catch (_: Exception) {}
        soundPool = null
        stopTarhimAudio()
        tvHotspotManager.stopTvHotspot()
        httpServer.stop()
        bluetoothServer.stop()
        nsdHelper.unregisterService()
        dbHelper.close()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterFullscreen()
    }

    @Suppress("DEPRECATION")
    private fun enterFullscreen() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (approvalOverlay == null) {
            activeAdminPanel?.let { panel ->
                if (panel.handleKeyEvent(event.keyCode, event)) {
                    return true
                }
            }
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && qrOverlay != null) {
                hideQrPairingOverlay()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // TV Remote D-Pad / Keyboard Menu/Enter/F12 key opens QR Pairing & Admin Menu overlay
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (adminPanelOverlay != null) {
            return super.onKeyDown(keyCode, event)
        }
        if (keyCode == KeyEvent.KEYCODE_MENU ||
            keyCode == KeyEvent.KEYCODE_INFO ||
            keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_F12
        ) {
            if (approvalOverlay == null) {
                if (qrOverlay == null) showQrPairingOverlay() else hideQrPairingOverlay()
                return true
            }
        }
        if ((keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) && qrOverlay != null) {
            hideQrPairingOverlay()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun seedDefaultSliderMediaIfEmpty() {
        if (dbHelper.getAllPlaylists(includeDeleted = true).isNotEmpty()) return

        data class DefaultSlideSpec(
            val id: String,
            val assetFile: String,
            val title: String,
            val mimeType: String,
            val mediaType: String,
            val durationSec: Int,
            val fitMode: String
        )

        val defaults = listOf(
            DefaultSlideSpec(
                id = "def_makkah_night",
                assetFile = "default_slide_2_makkah_night.jpg",
                title = "Masjidil Haram Makkah",
                mimeType = "image/jpeg",
                mediaType = "IMAGE",
                durationSec = 10,
                fitMode = "FULL_SCREEN"
            ),
            DefaultSlideSpec(
                id = "def_kabah_door",
                assetFile = "default_slide_3_kabah_door.webp",
                title = "Pintu Emas Ka'bah",
                mimeType = "image/webp",
                mediaType = "IMAGE",
                durationSec = 10,
                fitMode = "FULL_SCREEN"
            ),
            DefaultSlideSpec(
                id = "def_nabawi_raudhah",
                assetFile = "default_slide_1_nabawi.jpg",
                title = "Raudhah Masjid Nabawi",
                mimeType = "image/jpeg",
                mediaType = "IMAGE",
                durationSec = 10,
                fitMode = "CENTER_SCREEN"
            ),
            DefaultSlideSpec(
                id = "def_makkah_madinah_vid",
                assetFile = "default_slide_4_makkah_madinah.mp4",
                title = "Cinematic Makkah & Madinah",
                mimeType = "video/mp4",
                mediaType = "VIDEO",
                durationSec = 30,
                fitMode = "FULL_SCREEN"
            )
        )

        val now = System.currentTimeMillis()
        for (spec in defaults) {
            try {
                val destFile = File(stagingManager.activeMediaDir, spec.assetFile)
                if (!destFile.exists()) {
                    assets.open("display/defaults/${spec.assetFile}").use { input ->
                        FileOutputStream(destFile).use { output -> input.copyTo(output) }
                    }
                }
                val sizeBytes = destFile.length()
                val sha = FileInputStream(destFile).use { ValidationUtils.sha256(it) }
                val dto = MediaAssetDto(
                    id = spec.id,
                    fileName = spec.assetFile,
                    originalName = spec.title,
                    mimeType = spec.mimeType,
                    mediaType = spec.mediaType,
                    sizeBytes = sizeBytes,
                    sha256 = sha,
                    durationSec = spec.durationSec,
                    createdAt = now,
                    updatedAt = now
                )
                dbHelper.addPosterSlideDirect(dto, spec.durationSec, spec.fitMode)
            } catch (_: Exception) {
            }
        }
    }

    private fun importPosterFromUri(uri: Uri) {
        try {
            val mimeType = contentResolver.getType(uri) ?: "image/jpeg"
            var displayName = "poster_${System.currentTimeMillis()}"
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
            val mediaId = "med_tv_${UUID.randomUUID().toString().take(8)}"
            val safeFileName = "$mediaId.$ext"
            val destFile = File(stagingManager.activeMediaDir, safeFileName)

            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output -> input.copyTo(output) }
            } ?: error("Gagal membaca file.")

            val sizeBytes = destFile.length()
            val (allowed, reason) = ValidationUtils.isAllowedMedia(safeFileName, mimeType, sizeBytes)
            if (!allowed) {
                destFile.delete()
                Toast.makeText(this, reason ?: "Format tidak didukung.", Toast.LENGTH_LONG).show()
                return
            }

            val sha = FileInputStream(destFile).use { ValidationUtils.sha256(it) }
            val mediaType = if (mimeType.startsWith("video/")) "VIDEO" else "IMAGE"
            val durationSec = if (mediaType == "VIDEO") 30 else dbHelper.getSettings().defaultSlideDurationSec
            val now = System.currentTimeMillis()
            val dto = MediaAssetDto(
                id = mediaId,
                fileName = safeFileName,
                originalName = displayName,
                mimeType = mimeType,
                mediaType = mediaType,
                sizeBytes = sizeBytes,
                sha256 = sha,
                durationSec = durationSec,
                createdAt = now,
                updatedAt = now
            )
            dbHelper.addPosterSlideDirect(dto, durationSec)
            webView.evaluateJavascript("window.onMasjidDataUpdated && window.onMasjidDataUpdated();", null)
            onPosterPickedCallback?.invoke()
            Toast.makeText(this, "Poster ditambahkan ke slide: $displayName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menambahkan poster: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importLogoFromUri(uri: Uri) {
        try {
            val mimeType = contentResolver.getType(uri) ?: "image/png"
            val ext = when (mimeType) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }
            val fileName = "mosque_logo_${System.currentTimeMillis()}.$ext"
            val destFile = File(stagingManager.activeMediaDir, fileName)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output -> input.copyTo(output) }
            } ?: error("Gagal membaca file logo.")

            val current = dbHelper.getSettings()
            dbHelper.saveSettingsDirect(current.copy(logoFileName = fileName))
            webView.evaluateJavascript("window.onMasjidDataUpdated && window.onMasjidDataUpdated();", null)
            onLogoPickedCallback?.invoke()
            Toast.makeText(this, "Logo masjid berhasil diperbarui!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal mengganti logo: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun startTvHotspotWithPermissions(onResult: (TvHotspotState) -> Unit) {
        pendingHotspotCallback = onResult
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
        } else {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        if (needed.isNotEmpty()) {
            hotspotPermissionLauncher.launch(needed.toTypedArray())
        } else {
            tvHotspotManager.startTvHotspot { state ->
                runOnUiThread { onResult(state) }
            }
        }
    }

    private fun showTvAdminPanel() {
        hideQrPairingOverlay()
        hideTvAdminPanel(lockSession = false)
        val withinGrace = lastAdminUnlockedMs > 0L && (System.currentTimeMillis() - lastAdminUnlockedMs) < 3 * 60 * 1000L
        val panel = TvAdminPanelOverlay(
            context = this,
            dbHelper = dbHelper,
            onPickPosterFile = { onImported ->
                lastAdminUnlockedMs = System.currentTimeMillis()
                onPosterPickedCallback = onImported
                posterPickerLauncher.launch(arrayOf("image/*", "video/mp4"))
            },
            onPickLogoFile = { onLogoSet ->
                lastAdminUnlockedMs = System.currentTimeMillis()
                onLogoPickedCallback = onLogoSet
                logoPickerLauncher.launch(arrayOf("image/*"))
            },
            onSimulatePhase = { mode ->
                runOnUiThread {
                    when (mode) {
                        "BEEP_TEST" -> playNativeBeep(isFinal = true)
                        "TARHIM_TEST" -> {
                            startTarhimAudio()
                            webView.evaluateJavascript("window.setTarhimBadge && window.setTarhimBadge(true, 'Tarhim • Uji Audio');", null)
                        }
                        "TARHIM_STOP" -> {
                            stopTarhimAudio()
                            webView.evaluateJavascript("window.setTarhimBadge && window.setTarhimBadge(false, '');", null)
                        }
                        "POWERSAVE" -> webView.evaluateJavascript("window.startPowerSaveSimulation && window.startPowerSaveSimulation(10);", null)
                        "FADHILAH" -> webView.evaluateJavascript("window.startFadhilahTest && window.startFadhilahTest();", null)
                        else -> webView.evaluateJavascript("window.startPrayerPhaseSimulation && window.startPrayerPhaseSimulation('$mode', 10, 'Dzuhur');", null)
                    }
                }
            },
            onTestPoster = { startIndex ->
                runOnUiThread {
                    webView.evaluateJavascript("window.testPosterSlideshow && window.testPosterSlideshow($startIndex);", null)
                }
            },
            onTestAnnouncement = { title, body, displayMode ->
                runOnUiThread {
                    val t = title.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")
                    val b = body.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")
                    val m = displayMode.replace("'", "")
                    webView.evaluateJavascript("window.testAnnouncementPreview && window.testAnnouncementPreview('$t', '$b', '$m');", null)
                }
            },
            onGetHotspotState = { tvHotspotManager.currentState },
            onStartTvHotspot = { cb -> startTvHotspotWithPermissions(cb) },
            onStopTvHotspot = { tvHotspotManager.stopTvHotspot() },
            onBuildPairingPayload = { model, ssid, pass ->
                val hs = tvHotspotManager.currentState
                val hostIp = if (model == ConnectionMethod.TV_HOTSPOT && hs.isActive) {
                    tvHotspotManager.refreshHostIp()
                } else {
                    NetworkUtils.getLocalIpv4Address()
                }
                pairingManager.generateQrPayload(
                    hostIp = hostIp,
                    port = ProtocolConstants.DEFAULT_HTTP_PORT,
                    bluetoothSupported = bluetoothServer.isSupported(),
                    btAddress = bluetoothServer.getAdapterAddressOrNull(),
                    connectionModel = model,
                    hotspotSsid = ssid,
                    hotspotPassword = pass
                )
            },
            onOpenWifiSettings = {
                lastAdminUnlockedMs = System.currentTimeMillis()
                runCatching { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
            },
            onGetBluetoothName = { bluetoothServer.getBluetoothName() },
            onGetCameraList = { cameraController.listAvailableCameras() },
            onSetBluetoothFriendlyName = {
                val mosque = dbHelper.getSettings().mosqueName.take(18)
                val ok = bluetoothServer.setFriendlyName("Jam Sholat $mosque")
                bluetoothServer.startIfAvailable()
                Toast.makeText(
                    this,
                    if (ok) "Nama Bluetooth diubah menjadi: Jam Sholat $mosque" else "Gagal ubah nama BT (ubah manual di Pengaturan Bluetooth TV).",
                    Toast.LENGTH_LONG
                ).show()
            },
            onMakeBluetoothDiscoverable = {
                lastAdminUnlockedMs = System.currentTimeMillis()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                ) {
                    btPermissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                } else {
                    bluetoothServer.startIfAvailable()
                }
                val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                    putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
                }
                runCatching { startActivity(intent) }.onFailure {
                    runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                }
            },
            onDataChanged = {
                lastAdminUnlockedMs = System.currentTimeMillis()
                runOnUiThread {
                    applyCameraDisplayState()
                    webView.evaluateJavascript("window.onMasjidDataUpdated && window.onMasjidDataUpdated();", null)
                }
            },
            onUnlocked = {
                lastAdminUnlockedMs = System.currentTimeMillis()
            },
            onPreviewDismiss = {
                // Keep session unlocked for 3 min while admin previews Uji Poster / Uji Pengumuman
                lastAdminUnlockedMs = System.currentTimeMillis()
                hideTvAdminPanel(lockSession = false)
            },
            onExplicitExit = { autoTimeout ->
                hideTvAdminPanel(lockSession = true)
                if (autoTimeout) {
                    Toast.makeText(this, "Panel Admin otomatis keluar (3 menit tidak digunakan).", Toast.LENGTH_LONG).show()
                }
            }
        )
        activeAdminPanel = panel
        val view = panel.buildView(startUnlocked = withinGrace)
        adminPanelOverlay = view
        // Prevent background WebView from stealing mouse/keyboard/remote focus while Admin Panel is active
        webView.clearFocus()
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false
        webView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        rootLayout.addView(view, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        view.bringToFront()
        panel.focusInitialControl()
    }

    private fun applyCameraDisplayState() {
        runOnUiThread {
            val s = dbHelper.getSettings()
            if (!s.cameraDisplayEnabled) {
                cameraController.stop()
                webView.setBackgroundColor(Color.BLACK)
                return@runOnUiThread
            }
            val hasPerm = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (!hasPerm) {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                return@runOnUiThread
            }
            webView.setBackgroundColor(Color.TRANSPARENT)
            cameraController.applySettings(s)
        }
    }

    private fun hideTvAdminPanel(lockSession: Boolean = true) {
        activeAdminPanel?.stopIdleTimer()
        adminPanelOverlay?.let { rootLayout.removeView(it) }
        adminPanelOverlay = null
        activeAdminPanel = null
        if (qrOverlay == null) {
            webView.isFocusable = true
            webView.isFocusableInTouchMode = true
            webView.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        if (lockSession) {
            lastAdminUnlockedMs = 0L
        }
    }

    private fun showQrPairingOverlay() {
        hideQrPairingOverlay()

        val ip = NetworkUtils.getLocalIpv4Address()
        val btSupported = bluetoothServer.isSupported()
        val qrPayload = pairingManager.generateQrPayload(
            hostIp = ip,
            port = ProtocolConstants.DEFAULT_HTTP_PORT,
            bluetoothSupported = btSupported,
            btAddress = bluetoothServer.getAdapterAddressOrNull()
        )
        val qrJson = json.encodeToString(qrPayload)
        val qrBitmap = QrCodeGenerator.generate(qrJson, 420)
        val freeMb = stagingManager.getFreeStorageBytes() / (1024 * 1024)

        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(215, 10, 18, 34))
            setOnClickListener { hideQrPairingOverlay() }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(48, 40, 48, 40)
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.rgb(24, 34, 54))
                cornerRadius = 28f
                setStroke(2, Color.argb(90, 255, 255, 255))
            }
            setOnClickListener { /* prevent backdrop dismiss */ }
        }

        val qrImage = ImageView(this).apply {
            setImageBitmap(qrBitmap)
            setPadding(16, 16, 16, 16)
            setBackgroundColor(Color.WHITE)
        }
        card.addView(qrImage, LinearLayout.LayoutParams(340, 340))

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 0, 0, 0)
        }

        infoCol.addView(TextView(this).apply {
            text = "Hubungkan HP Admin (Scan QR)"
            textSize = 24f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        })

        infoCol.addView(TextView(this).apply {
            text = "\nNama TV: ${qrPayload.tvName}\nAlamat Lokal: http://$ip:${qrPayload.port}\nPenyimpanan Kosong: $freeMb MB\nBluetooth Fallback: ${if (btSupported) "Tersedia" else "Tidak didukung (Gunakan Wi-Fi / Hotspot)"}\n\nSupport & Donasi: WA ${AppSupportInfo.SUPPORT_WHATSAPP_DISPLAY} • ${AppSupportInfo.SUPPORT_EMAIL}\n${AppSupportInfo.COPYRIGHT_TEXT}"
            textSize = 14f
            setTextColor(Color.rgb(210, 224, 240))
        })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 24, 0, 0)
        }

        val btnAdminTv = Button(this).apply {
            text = "Panel Admin TV (PIN)"
            setBackgroundColor(Color.rgb(21, 122, 60))
            setTextColor(Color.WHITE)
            setOnClickListener { showTvAdminPanel() }
        }
        val btnRefresh = Button(this).apply {
            text = "Muat Ulang QR"
            setOnClickListener { showQrPairingOverlay() }
        }
        val btnBackup = Button(this).apply {
            text = "Backup Lokal"
            setOnClickListener {
                val file = stagingManager.createLocalBackup()
                Toast.makeText(this@MainActivity, "Backup tersimpan: ${file.name}", Toast.LENGTH_LONG).show()
            }
        }
        val btnClose = Button(this).apply {
            text = "Tutup"
            setOnClickListener { hideQrPairingOverlay() }
        }

        btnRow.addView(btnAdminTv)
        btnRow.addView(btnRefresh)
        btnRow.addView(btnBackup)
        btnRow.addView(btnClose)
        infoCol.addView(btnRow)

        card.addView(infoCol, LinearLayout.LayoutParams(620, LinearLayout.LayoutParams.WRAP_CONTENT))
        backdrop.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        qrOverlay = backdrop
        rootLayout.addView(backdrop, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        btnClose.requestFocus()
    }

    private fun hideQrPairingOverlay() {
        qrOverlay?.let { rootLayout.removeView(it) }
        qrOverlay = null
    }

    private fun showApprovalDialog(req: PendingApprovalRequest) {
        hideQrPairingOverlay()
        approvalOverlay?.let { rootLayout.removeView(it) }

        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(220, 8, 15, 28))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(52, 44, 52, 44)
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Color.rgb(22, 33, 52))
                cornerRadius = 28f
                setStroke(3, Color.rgb(229, 160, 0))
            }
        }

        card.addView(TextView(this).apply {
            text = "Permintaan Koneksi Admin"
            textSize = 26f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        })

        card.addView(TextView(this).apply {
            text = "\nPerangkat HP: ${req.adminDeviceName}\nTV Tujuan: ${req.tvName}\nMetode: ${ConnectionMethod.label(req.connectionMethod)}"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(220, 232, 245))
        })

        card.addView(TextView(this).apply {
            text = "\nKode Verifikasi"
            textSize = 14f
            setTextColor(Color.rgb(180, 195, 215))
        })

        card.addView(TextView(this).apply {
            text = req.verificationCode
            textSize = 44f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.25f
        })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 32, 0, 0)
            gravity = Gravity.CENTER
        }

        val btnApprove = Button(this).apply {
            text = "  Setujui Koneksi  "
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = false
            setBackgroundColor(Color.rgb(21, 122, 60))
            setTextColor(Color.WHITE)
            setOnClickListener {
                pairingManager.approveSession(req.sessionId)
                rootLayout.removeView(backdrop)
                approvalOverlay = null
                Toast.makeText(this@MainActivity, "Koneksi ${req.adminDeviceName} disetujui.", Toast.LENGTH_SHORT).show()
            }
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(28, 1)
        }

        val btnReject = Button(this).apply {
            text = "  Tolak  "
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = false
            setBackgroundColor(Color.rgb(200, 30, 43))
            setTextColor(Color.WHITE)
            setOnClickListener {
                pairingManager.rejectSession(req.sessionId)
                rootLayout.removeView(backdrop)
                approvalOverlay = null
                Toast.makeText(this@MainActivity, "Koneksi ditolak.", Toast.LENGTH_SHORT).show()
            }
        }

        btnRow.addView(btnApprove)
        btnRow.addView(spacer)
        btnRow.addView(btnReject)
        card.addView(btnRow)

        backdrop.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        approvalOverlay = backdrop
        rootLayout.addView(backdrop, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        backdrop.bringToFront()
        backdrop.post { btnApprove.requestFocus() }
    }

    private fun initBeepAudio() {
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            soundPool = SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(attrs)
                .build().also { pool ->
                    soundBeepShortId = pool.load(this, R.raw.beep_short, 1)
                    soundBeepFinalId = pool.load(this, R.raw.beep_final, 1)
                }
        } catch (_: Exception) {
        }
    }

    private fun playNativeBeep(isFinal: Boolean) {
        runOnUiThread {
            try {
                val id = if (isFinal) soundBeepFinalId else soundBeepShortId
                val streamId = if (id != 0) soundPool?.play(id, 1.0f, 1.0f, 1, 0, 1.0f) ?: 0 else 0
                if (streamId == 0) {
                    // Fallback to MediaPlayer directly from bundled res/raw WAV
                    val resId = if (isFinal) R.raw.beep_final else R.raw.beep_short
                    val mp = MediaPlayer.create(this, resId)
                    mp?.setOnCompletionListener { it.release() }
                    mp?.start()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startTarhimAudio() {
        runOnUiThread {
            try {
                if (tarhimPlayer?.isPlaying == true) return@runOnUiThread
                stopTarhimAudioInternal()
                val afd = resources.openRawResourceFd(R.raw.tarhim_audio) ?: return@runOnUiThread
                val mp = MediaPlayer()
                try {
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    mp.setVolume(1.0f, 1.0f)
                    mp.setOnCompletionListener { player ->
                        try { player.release() } catch (_: Exception) {}
                        if (tarhimPlayer === player) tarhimPlayer = null
                        runOnUiThread {
                            webView.evaluateJavascript("window.onTarhimPlaybackEnded && window.onTarhimPlaybackEnded();", null)
                        }
                    }
                    mp.prepare()
                    mp.start()
                    tarhimPlayer = mp
                } catch (_: Exception) {
                    try { mp.release() } catch (_: Exception) {}
                } finally {
                    try { afd.close() } catch (_: Exception) {}
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun stopTarhimAudioInternal() {
        tarhimPlayer?.let { mp ->
            try {
                if (mp.isPlaying) mp.stop()
            } catch (_: Exception) {}
            try { mp.release() } catch (_: Exception) {}
        }
        tarhimPlayer = null
    }

    private fun stopTarhimAudio() {
        runOnUiThread { stopTarhimAudioInternal() }
    }

    inner class WebViewBridge {
        @JavascriptInterface
        fun getDisplayState(): String {
            val baseUrl = "http://127.0.0.1:${ProtocolConstants.DEFAULT_HTTP_PORT}"
            val clockOffsetMs = getSharedPreferences("masjid_tv_clock", MODE_PRIVATE)
                .getLong("clock_offset_ms", 0L)
            val state = dbHelper.buildDisplayState(baseUrl, currentSyncStatus, clockOffsetMs)
            return json.encodeToString(state)
        }

        @JavascriptInterface
        fun openTvAdminPanel() {
            runOnUiThread { showTvAdminPanel() }
        }

        @JavascriptInterface
        fun playCountdownBeep(isFinal: Boolean) {
            playNativeBeep(isFinal)
        }

        @JavascriptInterface
        fun startTarhim() {
            startTarhimAudio()
        }

        @JavascriptInterface
        fun stopTarhim() {
            stopTarhimAudio()
        }

        @JavascriptInterface
        fun setScreenDimmed(dimmed: Boolean) {
            runOnUiThread {
                val lp = window.attributes
                lp.screenBrightness = if (dimmed) 0.05f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        }
    }
}
