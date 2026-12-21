package com.masjiddigital.tv.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import com.masjiddigital.shared.*
import com.masjiddigital.tv.data.MasjidDatabaseHelper
import com.masjiddigital.tv.network.TvHotspotState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.*

/**
 * Direct On-TV Admin Panel protected by PIN 369 (AppSupportInfo.TV_ADMIN_PIN).
 * - Full Keyboard support: 0-9 (top row & numpad), Backspace, Enter, Escape, Tab/Arrows
 * - Full Mouse & Touch support: hover highlights, clickable controls, scrollable forms
 * - Full TV Remote D-Pad support: clear golden focus rings on every interactive control
 * - Auto-responsive layout using dp scaling & adaptive screen metrics (720p/1080p/4K/tablet/phone)
 */
class TvAdminPanelOverlay(
    private val context: Context,
    private val dbHelper: MasjidDatabaseHelper,
    private val onPickPosterFile: (onImported: () -> Unit) -> Unit,
    private val onPickLogoFile: (onLogoSet: () -> Unit) -> Unit,
    private val onSimulatePhase: (mode: String) -> Unit,
    private val onTestPoster: (startIndex: Int) -> Unit,
    private val onTestAnnouncement: (title: String, body: String, displayMode: String) -> Unit,
    private val onGetHotspotState: () -> TvHotspotState,
    private val onStartTvHotspot: (onResult: (TvHotspotState) -> Unit) -> Unit,
    private val onStopTvHotspot: () -> Unit,
    private val onBuildPairingPayload: (connectionModel: String, customSsid: String?, customPass: String?) -> PairingQrPayload,
    private val onOpenWifiSettings: () -> Unit,
    private val onGetBluetoothName: () -> String,
    private val onGetCameraList: () -> List<String>,
    private val onSetBluetoothFriendlyName: () -> Unit,
    private val onMakeBluetoothDiscoverable: () -> Unit,
    private val onDataChanged: () -> Unit,
    private val onUnlocked: () -> Unit,
    private val onPreviewDismiss: () -> Unit,
    private val onExplicitExit: (autoTimeout: Boolean) -> Unit
) {
    companion object {
        private const val IDLE_TIMEOUT_MS = 3 * 60 * 1000L // 3 minutes inactivity auto-exit
    }

    private val json = Json { encodeDefaults = true }
    private var selectedConnModel: String = ConnectionMethod.HOTSPOT
    private var editingAnnouncement: AnnouncementDto? = null
    private val density: Float = context.resources.displayMetrics.density
    private fun Int.dp(): Int = (this * density + 0.5f).toInt()
    private fun Float.dpF(): Float = this * density

    private val idleHandler = Handler(Looper.getMainLooper())
    private val idleRunnable = Runnable {
        if (!isPinMode) {
            onExplicitExit(true)
        }
    }

    private fun resetIdleTimer() {
        idleHandler.removeCallbacks(idleRunnable)
        if (!isPinMode) {
            idleHandler.postDelayed(idleRunnable, IDLE_TIMEOUT_MS)
        }
    }

    fun stopIdleTimer() {
        idleHandler.removeCallbacks(idleRunnable)
    }

    private val rootBackdrop = object : FrameLayout(context) {
        override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
            resetIdleTimer()
            return super.dispatchTouchEvent(ev)
        }

        override fun dispatchGenericMotionEvent(event: MotionEvent?): Boolean {
            resetIdleTimer()
            return super.dispatchGenericMotionEvent(event)
        }
    }.apply {
        setBackgroundColor(Color.argb(232, 8, 15, 28))
        isClickable = true
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    private var enteredPin = StringBuilder()
    private var isPinMode = true
    private var pinInputView: EditText? = null
    private var pinErrorView: TextView? = null
    private var initialFocusView: View? = null
    private var updatingPinText = false
    private var activeTabIndex = 0
    private var selectTabAction: ((Int) -> Unit)? = null

    fun focusInitialControl() {
        rootBackdrop.post {
            initialFocusView?.requestFocus()
        }
    }

    /**
     * Handles physical keyboard & remote key events cleanly when overlay is open.
     */
    fun handleKeyEvent(keyCode: Int, event: KeyEvent?): Boolean {
        val action = event?.action ?: KeyEvent.ACTION_DOWN
        resetIdleTimer()

        if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (action == KeyEvent.ACTION_DOWN) onExplicitExit(false)
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            val focused = rootBackdrop.findFocus()
            if (!isPinMode && focused is EditText) {
                if (action == KeyEvent.ACTION_DOWN) {
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(focused.windowToken, 0)
                    focused.clearFocus()
                }
                return true
            }
            if (action == KeyEvent.ACTION_DOWN) onExplicitExit(false)
            return true
        }

        if (isPinMode) {
            val digit = keyCodeToDigit(keyCode)
                ?: event?.unicodeChar?.let { ch -> if (ch in '0'.code..'9'.code) ch.toChar().toString() else null }
            if (digit != null) {
                if (action == KeyEvent.ACTION_DOWN) appendPinDigit(digit)
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL) {
                if (action == KeyEvent.ACTION_DOWN) backspacePin()
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (enteredPin.isNotEmpty()) {
                    if (action == KeyEvent.ACTION_DOWN) tryUnlockPin()
                    return true
                }
            }
            return false
        }

        // Keyboard shortcuts inside Admin Dashboard: F1..F7 switch tabs
        when (keyCode) {
            KeyEvent.KEYCODE_F1 -> { if (action == KeyEvent.ACTION_DOWN) selectTabAction?.invoke(0); return true }
            KeyEvent.KEYCODE_F2 -> { if (action == KeyEvent.ACTION_DOWN) selectTabAction?.invoke(1); return true }
            KeyEvent.KEYCODE_F3 -> { if (action == KeyEvent.ACTION_DOWN) selectTabAction?.invoke(2); return true }
            KeyEvent.KEYCODE_F4 -> { if (action == KeyEvent.ACTION_DOWN) selectTabAction?.invoke(3); return true }
            KeyEvent.KEYCODE_F5 -> { if (action == KeyEvent.ACTION_DOWN) selectTabAction?.invoke(4); return true }
            KeyEvent.KEYCODE_F6 -> { if (action == KeyEvent.ACTION_DOWN) selectTabAction?.invoke(5); return true }
            KeyEvent.KEYCODE_F7 -> { if (action == KeyEvent.ACTION_DOWN) selectTabAction?.invoke(6); return true }
        }
        return false
    }

    private fun keyCodeToDigit(keyCode: Int): String? = when (keyCode) {
        KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> "0"
        KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> "1"
        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> "2"
        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> "3"
        KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> "4"
        KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> "5"
        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> "6"
        KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> "7"
        KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> "8"
        KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> "9"
        else -> null
    }

    private fun updatePinDisplay() {
        val masked = (0 until 3).joinToString("  ") { idx ->
            if (idx < enteredPin.length) "●" else "_"
        }
        updatingPinText = true
        pinInputView?.setText(masked)
        pinInputView?.setSelection(masked.length)
        updatingPinText = false
    }

    private fun appendPinDigit(digit: String) {
        pinErrorView?.text = ""
        if (enteredPin.length < 3) {
            enteredPin.append(digit)
            updatePinDisplay()
            if (enteredPin.length == 3) {
                tryUnlockPin()
            }
        }
    }

    private fun backspacePin() {
        pinErrorView?.text = ""
        if (enteredPin.isNotEmpty()) {
            enteredPin.deleteCharAt(enteredPin.length - 1)
            updatePinDisplay()
        }
    }

    private fun tryUnlockPin() {
        if (enteredPin.toString() == AppSupportInfo.TV_ADMIN_PIN) {
            isPinMode = false
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            pinInputView?.let { imm?.hideSoftInputFromWindow(it.windowToken, 0) }
            onUnlocked()
            resetIdleTimer()
            showAdminDashboard()
            focusInitialControl()
        } else {
            pinErrorView?.text = "PIN salah. Silakan coba lagi."
            enteredPin.clear()
            updatePinDisplay()
        }
    }

    fun buildView(startUnlocked: Boolean = false): View {
        return if (startUnlocked) {
            isPinMode = false
            resetIdleTimer()
            showAdminDashboard()
            rootBackdrop
        } else {
            buildPinGateView()
        }
    }

    fun buildPinGateView(): View {
        rootBackdrop.removeAllViews()
        isPinMode = true
        enteredPin.clear()

        val dm = context.resources.displayMetrics
        val widthDp = dm.widthPixels / density
        val heightDp = dm.heightPixels / density
        val isLandscape = widthDp >= 540f
        val compact = heightDp < 500f

        val padH = (if (compact) 16 else 22).dp()
        val padV = (if (compact) 12 else 18).dp()

        val card = LinearLayout(context).apply {
            orientation = if (isLandscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV)
            gravity = Gravity.CENTER
            background = roundedBg(Color.rgb(22, 33, 52), 18f.dpF(), Color.rgb(229, 160, 0), 2.dp())
        }

        // Left / Top Info & PIN Box Column
        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            if (isLandscape) {
                setPadding(0, 0, 18.dp(), 0)
            }
        }

        infoCol.addView(TextView(context).apply {
            text = "Panel Admin TV"
            textSize = if (compact) 18f else 22f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        })

        infoCol.addView(TextView(context).apply {
            text = "Ketik PIN (Keyboard 0-9)\natau klik / pilih angka di keypad"
            textSize = if (compact) 11.5f else 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(190, 206, 224))
            setPadding(0, 4.dp(), 0, 10.dp())
        })

        val pinEdit = EditText(context).apply {
            setText("_  _  _")
            textSize = if (compact) 22f else 26f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
            isSingleLine = true
            isCursorVisible = false
            isFocusable = true
            isFocusableInTouchMode = true
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(14.dp(), 8.dp(), 14.dp(), 8.dp())
            background = roundedBg(Color.rgb(15, 23, 42), 12f.dpF(), Color.argb(110, 250, 204, 21), 1.dp())
            setOnEditorActionListener { _, _, _ ->
                if (enteredPin.isNotEmpty()) tryUnlockPin()
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (updatingPinText) return
                    val digits = s?.toString()?.filter { it.isDigit() } ?: ""
                    if (digits.isNotEmpty()) {
                        digits.forEach { d -> appendPinDigit(d.toString()) }
                    } else {
                        updatePinDisplay()
                    }
                }
            })
        }
        pinInputView = pinEdit
        val pinBoxW = (if (isLandscape) 190 else 210).dp()
        infoCol.addView(pinEdit, LinearLayout.LayoutParams(pinBoxW, LinearLayout.LayoutParams.WRAP_CONTENT))

        val errorLabel = TextView(context).apply {
            text = ""
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(248, 113, 113))
            setPadding(0, 5.dp(), 0, 6.dp())
        }
        pinErrorView = errorLabel
        infoCol.addView(errorLabel)

        val btnCancel = makeInteractiveButton("Keluar Panel (Esc)", Color.rgb(51, 65, 85), 12f) { onExplicitExit(false) }
        infoCol.addView(btnCancel, LinearLayout.LayoutParams(pinBoxW, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 4.dp()
        })

        infoCol.addView(TextView(context).apply {
            text = AppSupportInfo.COPYRIGHT_TEXT
            textSize = 11f
            setTextColor(Color.rgb(148, 163, 184))
            setPadding(0, 8.dp(), 0, 0)
        })

        // Responsive 3x4 keypad (auto-scaled to heightDp & widthDp so it NEVER clips on 720p/1080p/4K TVs)
        val grid = GridLayout(context).apply {
            columnCount = 3
            rowCount = 4
        }

        val btnW = ((widthDp * (if (isLandscape) 0.095f else 0.22f)).toInt().coerceIn(66, 92)).dp()
        val btnH = ((heightDp * (if (isLandscape) 0.115f else 0.085f)).toInt().coerceIn(36, 52)).dp()
        val btnMargin = 4.dp()

        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "Hapus", "0", "Masuk")
        var firstKeyBtn: Button? = null
        keys.forEach { label ->
            val baseColor = when (label) {
                "Masuk" -> Color.rgb(21, 122, 60)
                "Hapus" -> Color.rgb(185, 28, 28)
                else -> Color.rgb(38, 54, 82)
            }
            val btn = makeInteractiveButton(label, baseColor, if (label.length == 1) 16f else 11.5f) {
                when (label) {
                    "Hapus" -> backspacePin()
                    "Masuk" -> tryUnlockPin()
                    else -> appendPinDigit(label)
                }
            }
            if (firstKeyBtn == null) firstKeyBtn = btn
            val lp = GridLayout.LayoutParams().apply {
                width = btnW
                height = btnH
                setMargins(btnMargin, btnMargin, btnMargin, btnMargin)
            }
            grid.addView(btn, lp)
        }

        card.addView(infoCol)
        card.addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            if (!isLandscape) topMargin = 8.dp()
        })

        if (isLandscape) {
            // Fits easily within safe TV overscan bounds without clipping
            rootBackdrop.addView(
                card,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
        } else {
            val scroll = ScrollView(context).apply { isFillViewport = true }
            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
                setPadding(12.dp(), 16.dp(), 12.dp(), 16.dp())
                addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            scroll.addView(box)
            rootBackdrop.addView(scroll, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }

        initialFocusView = firstKeyBtn
        return rootBackdrop
    }

    private fun showAdminDashboard() {
        rootBackdrop.removeAllViews()

        val dm = context.resources.displayMetrics
        val widthDp = dm.widthPixels / density
        val isWide = widthDp >= 720f
        val pad = if (isWide) 20.dp() else 12.dp()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, if (isWide) 14.dp() else 10.dp(), pad, if (isWide) 14.dp() else 10.dp())
            background = roundedBg(Color.rgb(20, 30, 48), 18f.dpF(), Color.argb(95, 255, 255, 255), 2.dp())
        }

        // Top Title + Copyright + Close Row
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(TextView(context).apply {
            text = "Panel Admin TV — Masjid Digital"
            textSize = if (isWide) 20f else 16f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (isWide) {
            headerRow.addView(TextView(context).apply {
                text = AppSupportInfo.COPYRIGHT_TEXT
                textSize = 12f
                setTextColor(Color.rgb(250, 204, 21))
                setPadding(0, 0, 14.dp(), 0)
            })
        }

        val btnClose = makeInteractiveButton("Keluar Panel (Esc)", Color.rgb(185, 28, 28), 12f) { onExplicitExit(false) }
        headerRow.addView(btnClose)
        container.addView(headerRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Auto-responsive Tab Bar (Horizontally scrollable on narrow screens, full-width on wide screens)
        val tabBarScroll = HorizontalScrollView(context).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
        }
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10.dp(), 0, 10.dp())
        }
        tabBarScroll.addView(tabRow)

        val contentScroll = ScrollView(context).apply {
            isFillViewport = true
        }
        val contentHost = FrameLayout(context)
        contentScroll.addView(contentHost)

        val tabButtons = mutableListOf<Button>()
        fun selectTab(index: Int) {
            activeTabIndex = index
            tabButtons.forEachIndexed { idx, b ->
                val activeColor = if (idx == index) Color.rgb(21, 122, 60) else Color.rgb(38, 54, 82)
                b.background = makeInteractiveBg(activeColor, 10f.dpF())
            }
            contentHost.removeAllViews()
            val tabView = when (index) {
                0 -> buildSettingsTab(isWide)
                1 -> buildScheduleTab(isWide)
                2 -> buildAnnouncementsTab { selectTab(2) }
                3 -> buildPostersTab { selectTab(3) }
                4 -> buildConnectionQrTab(isWide) { selectTab(4) }
                5 -> buildSupportTab(isWide)
                else -> buildPrdHtmlTab()
            }
            contentHost.addView(tabView)
        }
        selectTabAction = ::selectTab

        val tabTitles = listOf("1. Masjid", "2. Jadwal", "3. Info", "4. Poster", "5. Koneksi & QR", "6. Support", "7. PRD")
        tabTitles.forEachIndexed { idx, title ->
            val btn = makeInteractiveButton(title, Color.rgb(38, 54, 82), 12f) { selectTab(idx) }
            tabButtons.add(btn)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = if (idx < tabTitles.lastIndex) 8.dp() else 0
            }
            tabRow.addView(btn, lp)
        }

        container.addView(tabBarScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        container.addView(contentScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Safe TV overscan margins (90% width x 88% height) so outer buttons never clip on TV edges
        val panelW = (dm.widthPixels * 0.90f).toInt()
        val panelH = (dm.heightPixels * 0.88f).toInt()
        rootBackdrop.addView(container, FrameLayout.LayoutParams(panelW, panelH, Gravity.CENTER))

        selectTab(0)
        initialFocusView = tabButtons.firstOrNull()
        initialFocusView?.requestFocus()
    }

    private fun buildSettingsTab(isWide: Boolean): View {
        val s = dbHelper.getSettings()
        var selectedTheme = s.displayTheme
        var selectedPalette = s.colorPalette
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4.dp(), 4.dp(), 4.dp(), 12.dp())
        }

        // Theme Style Selector
        form.addView(TextView(context).apply {
            text = "Tema Tampilan TV"
            textSize = 12f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 4.dp())
        })
        lateinit var btnTheme1: Button
        lateinit var btnTheme2: Button
        fun refreshThemeBtns() {
            btnTheme1.background = makeInteractiveBg(
                if (selectedTheme == "AL_JABBAR") Color.rgb(21, 122, 60) else Color.rgb(38, 54, 82),
                10f.dpF()
            )
            btnTheme2.background = makeInteractiveBg(
                if (selectedTheme == "ROYAL_ANALOG") Color.rgb(11, 104, 199) else Color.rgb(38, 54, 82),
                10f.dpF()
            )
        }
        btnTheme1 = makeInteractiveButton("Tema 1: Modern Frosted (Al-Jabbar)", Color.rgb(38, 54, 82), 12f) {
            selectedTheme = "AL_JABBAR"
            refreshThemeBtns()
        }
        btnTheme2 = makeInteractiveButton("Tema 2: Royal Blue Analog (Nurul Himmah)", Color.rgb(38, 54, 82), 12f) {
            selectedTheme = "ROYAL_ANALOG"
            refreshThemeBtns()
        }
        refreshThemeBtns()
        form.addView(makeResponsiveRow(btnTheme1, btnTheme2, isWide).apply {
            setPadding(0, 0, 0, 8.dp())
        })

        // Color Palette Selector
        form.addView(TextView(context).apply {
            text = "Palet Warna Tampilan"
            textSize = 12f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 4.dp())
        })
        val paletteOptions = listOf(
            Triple("DEFAULT", "Klasik", Color.rgb(71, 85, 105)),
            Triple("EMERALD_GOLD", "Zamrud", Color.rgb(21, 122, 60)),
            Triple("ROYAL_BLUE", "Biru Royal", Color.rgb(11, 104, 199)),
            Triple("MAROON_GOLD", "Marun", Color.rgb(153, 27, 27)),
            Triple("TEAL_DARK", "Toska", Color.rgb(13, 115, 119))
        )
        val paletteScroll = HorizontalScrollView(context).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
        }
        val paletteRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 8.dp())
        }
        val paletteBtns = mutableListOf<Pair<String, Button>>()
        fun refreshPaletteBtns() {
            paletteBtns.forEach { (code, btn) ->
                val optColor = paletteOptions.first { it.first == code }.third
                val isSel = selectedPalette == code
                btn.background = if (isSel) {
                    roundedBg(optColor, 10f.dpF(), Color.rgb(250, 204, 21), 3.dp())
                } else {
                    makeInteractiveBg(Color.rgb(38, 54, 82), 10f.dpF())
                }
            }
        }
        paletteOptions.forEachIndexed { idx, (code, label, _) ->
            val btn = makeInteractiveButton(label, Color.rgb(38, 54, 82), 12f) {
                selectedPalette = code
                refreshPaletteBtns()
            }
            paletteBtns.add(code to btn)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (idx < paletteOptions.lastIndex) marginEnd = 6.dp()
            }
            paletteRow.addView(btn, lp)
        }
        refreshPaletteBtns()
        paletteScroll.addView(paletteRow)
        form.addView(paletteScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val etName = makeField("Nama Masjid", s.mosqueName)
        val etAddress = makeField("Alamat / Subjudul", s.mosqueAddress)
        val etTz = makeField("Zona Waktu (mis. Asia/Jakarta)", s.timezone)
        val etGregOffset = makeField("Adjustment Tanggal Masehi (+/- hari)", s.gregorianOffsetDays.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED)
        val etHijri = makeField("Adjustment Tanggal Hijriah (+/- hari)", s.hijriOffsetDays.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED)
        val etClock = makeField("Koreksi Jam (menit)", s.clockCorrectionMinutes.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED)
        val etSlide = makeField("Durasi Slide Default (detik)", s.defaultSlideDurationSec.toString(), InputType.TYPE_CLASS_NUMBER)
        val etIqomah = makeField("Durasi Countdown Iqomah (menit)", s.iqomahMinutes.toString(), InputType.TYPE_CLASS_NUMBER)
        val etBreak = makeField("Durasi Waktu Break Sholat (menit)", s.prayerBreakMinutes.toString(), InputType.TYPE_CLASS_NUMBER)
        val etPowerStart = makeField("Mulai Senyap Hemat Energi (HH:mm)", s.powerSaveStartTime)
        val etPowerDur = makeField("Durasi Hemat Energi (jam, custom ketik / +/-)", s.powerSaveDurationHours.toString(), InputType.TYPE_CLASS_NUMBER)
        val etJumatMin = makeField("Durasi Khutbah & Sholat Jumat (menit)", s.jumatKhutbahMinutes.toString(), InputType.TYPE_CLASS_NUMBER)
        val etKhatib = makeField("Nama Khatib Jumat (opsional)", s.jumatKhatibName)
        val etFadhilahMin = makeField("Tampil Fadhilah Menjelang Sholat (menit)", s.fadhilahLeadMinutes.toString(), InputType.TYPE_CLASS_NUMBER)
        val etTarhimMin = makeField("Mulai Tarhim Sebelum Adzan (menit)", s.tarhimLeadMinutes.toString(), InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_ACTION_DONE)

        // Logo Masjid Picker Row
        val btnPickLogo = makeInteractiveButton("Ganti Logo Masjid (PNG/JPG)", Color.rgb(11, 104, 199), 12f) {
            onPickLogoFile { selectTabAction?.invoke(0) }
        }
        val btnResetLogo = makeInteractiveButton("Reset Logo Bawaan", Color.rgb(71, 85, 105), 12f) {
            dbHelper.saveSettingsDirect(dbHelper.getSettings().copy(logoFileName = null))
            onDataChanged()
            Toast.makeText(context, "Logo dikembalikan ke bawaan.", Toast.LENGTH_SHORT).show()
        }
        form.addView(makeResponsiveRow(btnPickLogo, btnResetLogo, isWide).apply {
            setPadding(0, 0, 0, 8.dp())
        })

        // Status Sinkron Waktu Aplikasi (mengikuti jam HP Admin atau jam sistem TV)
        val clockPrefs = context.getSharedPreferences("masjid_tv_clock", Context.MODE_PRIVATE)
        val syncLabel = clockPrefs.getString("last_time_sync_label", null) ?: "Mengikuti Jam Sistem TV Box"
        val timeStatusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10.dp(), 6.dp(), 10.dp(), 6.dp())
            background = roundedBg(Color.rgb(24, 36, 58), 10f.dpF(), Color.argb(65, 147, 197, 253), 1.dp())
            addView(TextView(context).apply {
                text = "Sumber Waktu Aplikasi: $syncLabel"
                textSize = 12f
                setTextColor(Color.rgb(190, 224, 255))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(makeInteractiveButton("Reset ke Jam TV", Color.rgb(71, 85, 105), 11f) {
                clockPrefs.edit().putLong("clock_offset_ms", 0L).remove("last_time_sync_label").apply()
                onDataChanged()
                Toast.makeText(context, "Waktu aplikasi kembali mengikuti jam sistem TV.", Toast.LENGTH_SHORT).show()
                selectTabAction?.invoke(0)
            })
        }
        form.addView(timeStatusRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 8.dp()
        })

        if (isWide) {
            form.addView(makeResponsiveRow(etName.first, etAddress.first, true))
            form.addView(makeResponsiveRow(etTz.first, etSlide.first, true))
            form.addView(makeResponsiveRow(etGregOffset.first, etHijri.first, true))
            form.addView(makeResponsiveRow(etClock.first, etIqomah.first, true))
            form.addView(makeResponsiveRow(etBreak.first, etPowerStart.first, true))
            form.addView(makeResponsiveRow(etJumatMin.first, etKhatib.first, true))
            form.addView(makeResponsiveRow(etFadhilahMin.first, etTarhimMin.first, true))
        } else {
            listOf(etName.first, etAddress.first, etTz.first, etGregOffset.first, etHijri.first, etClock.first, etSlide.first, etIqomah.first, etBreak.first, etPowerStart.first, etJumatMin.first, etKhatib.first, etFadhilahMin.first, etTarhimMin.first).forEach { form.addView(it) }
        }

        // Power-Save Duration row with - / + quick buttons & editable custom field
        val powerDurRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(etPowerDur.first, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8.dp() })
            addView(makeInteractiveButton("-1 Jam", Color.rgb(51, 65, 85), 12f) {
                val cur = (etPowerDur.second.text.toString().toIntOrNull() ?: 5).coerceIn(1, 18)
                etPowerDur.second.setText((cur - 1).coerceAtLeast(1).toString())
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = 6.dp(); bottomMargin = 6.dp() })
            addView(makeInteractiveButton("+1 Jam", Color.rgb(51, 65, 85), 12f) {
                val cur = (etPowerDur.second.text.toString().toIntOrNull() ?: 5).coerceIn(1, 18)
                etPowerDur.second.setText((cur + 1).coerceAtMost(18).toString())
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 6.dp() })
        }
        form.addView(powerDurRow)

        val cbMuadzin = makeCheckbox("Badge Mode Muadzin", s.muadzinMode)
        val cbMuted = makeCheckbox("Mute Audio", s.audioMuted)
        val cbSeconds = makeCheckbox("Tampilkan Detik", s.showSeconds)
        val cbIqomah = makeCheckbox("Mode Iqomah Countdown", s.iqomahEnabled)
        val cbBreak = makeCheckbox("Mode Break Sholat", s.prayerBreakEnabled)
        val cbPowerSave = makeCheckbox("Senyap Hemat Energi Malam", s.powerSaveEnabled)
        val cbJumat = makeCheckbox("Mode Khutbah & Sholat Jumat", s.jumatModeEnabled)
        val cbFadhilah = makeCheckbox("Aktifkan Fadhilah Sholat (+ Kitab)", s.fadhilahEnabled)
        val cbTarhim = makeCheckbox("Aktifkan Tarhim Sebelum Adzan", s.tarhimEnabled)

        if (isWide) {
            val cbRow1 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 6.dp(), 0, 2.dp())
                addView(cbMuadzin, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(cbMuted, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(cbSeconds, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            val cbRow2 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 2.dp(), 0, 2.dp())
                addView(cbIqomah, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(cbBreak, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(cbPowerSave, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            val cbRow3 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 2.dp(), 0, 6.dp())
                addView(cbJumat, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(cbFadhilah, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(cbTarhim, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            form.addView(cbRow1)
            form.addView(cbRow2)
            form.addView(cbRow3)
        } else {
            listOf(cbMuadzin, cbMuted, cbSeconds, cbIqomah, cbBreak, cbPowerSave, cbJumat, cbFadhilah, cbTarhim).forEach { form.addView(it) }
        }

        val btnSave = makeInteractiveButton("Simpan Pengaturan & Perbarui Layar TV", Color.rgb(21, 122, 60), 14f) {
            val currentLatest = dbHelper.getSettings()
            val startTimeVal = etPowerStart.second.text.toString().trim().let {
                if (ValidationUtils.isValidTime(it)) it else "22:00"
            }
            val updated = currentLatest.copy(
                mosqueName = etName.second.text.toString().trim().ifBlank { "MASJID AL-JABBAR" },
                mosqueAddress = etAddress.second.text.toString().trim(),
                timezone = etTz.second.text.toString().trim().ifBlank { "Asia/Jakarta" },
                gregorianOffsetDays = etGregOffset.second.text.toString().toIntOrNull() ?: 0,
                hijriOffsetDays = etHijri.second.text.toString().toIntOrNull() ?: 0,
                clockCorrectionMinutes = etClock.second.text.toString().toIntOrNull() ?: 0,
                defaultSlideDurationSec = (etSlide.second.text.toString().toIntOrNull() ?: 10).coerceIn(3, 120),
                iqomahEnabled = cbIqomah.isChecked,
                iqomahMinutes = (etIqomah.second.text.toString().toIntOrNull() ?: 10).coerceIn(1, 60),
                prayerBreakEnabled = cbBreak.isChecked,
                prayerBreakMinutes = (etBreak.second.text.toString().toIntOrNull() ?: 15).coerceIn(1, 60),
                powerSaveEnabled = cbPowerSave.isChecked,
                powerSaveStartTime = startTimeVal,
                powerSaveDurationHours = (etPowerDur.second.text.toString().toIntOrNull() ?: 5).coerceIn(1, 18),
                jumatModeEnabled = cbJumat.isChecked,
                jumatKhutbahMinutes = (etJumatMin.second.text.toString().toIntOrNull() ?: 35).coerceIn(5, 90),
                jumatKhatibName = etKhatib.second.text.toString().trim(),
                fadhilahEnabled = cbFadhilah.isChecked,
                fadhilahLeadMinutes = (etFadhilahMin.second.text.toString().toIntOrNull() ?: 15).coerceIn(1, 60),
                tarhimEnabled = cbTarhim.isChecked,
                tarhimLeadMinutes = (etTarhimMin.second.text.toString().toIntOrNull() ?: 18).coerceIn(1, 60),
                displayTheme = selectedTheme,
                colorPalette = selectedPalette,
                muadzinMode = cbMuadzin.isChecked,
                audioMuted = cbMuted.isChecked,
                showSeconds = cbSeconds.isChecked
            )
            dbHelper.saveSettingsDirect(updated)
            onDataChanged()
            Toast.makeText(context, "Pengaturan masjid berhasil disimpan & TV diperbarui!", Toast.LENGTH_SHORT).show()
        }
        form.addView(btnSave, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dp()
        })

        // Quick simulation test buttons in clean responsive rows (never clipped)
        val btnTestBeep = makeInteractiveButton("Tes Bunyi Bip (Cek Speaker TV)", Color.rgb(13, 115, 119), 12f) {
            onSimulatePhase("BEEP_TEST")
            Toast.makeText(context, "Memutar bunyi bip — pastikan volume TV / HDMI tidak mute.", Toast.LENGTH_SHORT).show()
        }
        form.addView(btnTestBeep, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dp()
            bottomMargin = 6.dp()
        })
        val btnTestTarhim = makeInteractiveButton("Uji Audio Tarhim", Color.rgb(6, 95, 70), 12f) {
            onSimulatePhase("TARHIM_TEST")
            Toast.makeText(context, "Memutar audio Tarhim (otomatis 18 mnt sebelum adzan).", Toast.LENGTH_SHORT).show()
        }
        val btnStopTarhim = makeInteractiveButton("Stop Tarhim", Color.rgb(153, 27, 27), 12f) {
            onSimulatePhase("TARHIM_STOP")
            Toast.makeText(context, "Audio Tarhim dihentikan.", Toast.LENGTH_SHORT).show()
        }
        form.addView(makeResponsiveRow(btnTestTarhim, btnStopTarhim, true).apply { setPadding(0, 0, 0, 6.dp()) })
        val btnTestPreAdzan = makeInteractiveButton("Uji Masuk Sholat (10d)", Color.rgb(180, 83, 9), 12f) {
            onPreviewDismiss()
            onSimulatePhase("PREADZAN")
        }
        val btnTestFadhilah = makeInteractiveButton("Uji Fadhilah Sholat", Color.rgb(11, 104, 199), 12f) {
            onPreviewDismiss()
            onSimulatePhase("FADHILAH")
        }
        form.addView(makeResponsiveRow(btnTestPreAdzan, btnTestFadhilah, true).apply { setPadding(0, 0, 0, 6.dp()) })
        val btnTestIqomah = makeInteractiveButton("Uji Iqomah (10d)", Color.rgb(217, 119, 6), 12f) {
            onPreviewDismiss()
            onSimulatePhase("IQOMAH")
        }
        val btnTestBreak = makeInteractiveButton("Uji Break (10d)", Color.rgb(71, 85, 105), 12f) {
            onPreviewDismiss()
            onSimulatePhase("BREAK")
        }
        val btnTestJumat = makeInteractiveButton("Uji Jumat (10d)", Color.rgb(15, 92, 54), 12f) {
            onPreviewDismiss()
            onSimulatePhase("JUMAT")
        }
        val btnTestSleep = makeInteractiveButton("Uji Hemat Energi (10d)", Color.rgb(30, 41, 59), 12f) {
            onPreviewDismiss()
            onSimulatePhase("POWERSAVE")
        }
        form.addView(makeResponsiveRow(btnTestIqomah, btnTestBreak, true).apply { setPadding(0, 0, 0, 6.dp()) })
        form.addView(makeResponsiveRow(btnTestJumat, btnTestSleep, true))
        return form
    }

    private fun buildScheduleTab(isWide: Boolean): View {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val existing = dbHelper.getScheduleByDate(today) ?: dbHelper.getAllSchedules().firstOrNull()
            ?: PrayerScheduleDto(today, today, "03:47", "03:57", "05:17", "11:42", "15:08", "17:59", "19:15")

        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4.dp(), 4.dp(), 4.dp(), 12.dp())
        }

        // Offline Coordinate-based Prayer Schedule Sync (Kemenag RI standard)
        val curSettings = dbHelper.getSettings()
        val coordBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
            background = roundedBg(Color.rgb(30, 41, 59), 12f.dpF(), Color.argb(80, 250, 204, 21), 1.dp())
        }
        coordBox.addView(TextView(context).apply {
            text = "Sinkron Jadwal Sholat Otomatis dari Koordinat Lokasi (Offline Kemenag RI)"
            textSize = 13f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 6.dp())
        })
        val etLat = makeField("Latitude (mis. -7.8014)", curSettings.latitude.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED)
        val etLng = makeField("Longitude (mis. 110.3647)", curSettings.longitude.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED)
        coordBox.addView(makeResponsiveRow(etLat.first, etLng.first, isWide))
        val btnCalcCoord = makeInteractiveButton("Generate & Sinkron Jadwal 30 Hari dari Koordinat", Color.rgb(11, 104, 199), 13f) {
            val lat = etLat.second.text.toString().trim().toDoubleOrNull()
            val lng = etLng.second.text.toString().trim().toDoubleOrNull()
            if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
                Toast.makeText(context, "Koordinat tidak valid (Latitude -90..90, Longitude -180..180).", Toast.LENGTH_LONG).show()
                return@makeInteractiveButton
            }
            val tzOffset = PrayerTimeCalculator.timezoneOffsetFromName(curSettings.timezone)
            val generated = PrayerTimeCalculator.generateSchedules(lat, lng, tzOffset, daysCount = 30)
            dbHelper.saveSettingsDirect(curSettings.copy(latitude = lat, longitude = lng))
            generated.forEach { dbHelper.upsertScheduleDirect(it) }
            onDataChanged()
            Toast.makeText(context, "Berhasil generate & sinkron ${generated.size} hari jadwal sholat!", Toast.LENGTH_LONG).show()
            selectTabAction?.invoke(1)
        }
        coordBox.addView(btnCalcCoord, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 4.dp() })
        form.addView(coordBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12.dp() })

        val etDate = makeField("Edit Manual Tanggal (YYYY-MM-DD)", existing.date)
        val etImsak = makeField("Imsak (HH:mm)", existing.imsak)
        val etSubuh = makeField("Subuh (HH:mm)", existing.subuh)
        val etTerbit = makeField("Terbit / Syuruq (HH:mm)", existing.syuruq)
        val etDzuhur = makeField("Dzuhur (HH:mm)", existing.dzuhur)
        val etAshar = makeField("Ashar (HH:mm)", existing.ashar)
        val etMaghrib = makeField("Maghrib (HH:mm)", existing.maghrib)
        val etIsya = makeField("Isya (HH:mm)", existing.isya, InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_DONE)

        form.addView(etDate.first)
        form.addView(makeResponsiveRow(etImsak.first, etSubuh.first, isWide))
        form.addView(makeResponsiveRow(etTerbit.first, etDzuhur.first, isWide))
        form.addView(makeResponsiveRow(etAshar.first, etMaghrib.first, isWide))
        form.addView(etIsya.first)

        val errView = TextView(context).apply {
            setTextColor(Color.rgb(248, 113, 113))
            textSize = 13f
            setPadding(0, 4.dp(), 0, 4.dp())
        }
        form.addView(errView)

        val btnSave = makeInteractiveButton("Simpan Jadwal Sholat & Perbarui Layar TV", Color.rgb(21, 122, 60), 14f) {
            val dateVal = etDate.second.text.toString().trim()
            val dto = PrayerScheduleDto(
                id = dateVal,
                date = dateVal,
                imsak = etImsak.second.text.toString().trim(),
                subuh = etSubuh.second.text.toString().trim(),
                syuruq = etTerbit.second.text.toString().trim(),
                dzuhur = etDzuhur.second.text.toString().trim(),
                ashar = etAshar.second.text.toString().trim(),
                maghrib = etMaghrib.second.text.toString().trim(),
                isya = etIsya.second.text.toString().trim()
            )
            val errors = ValidationUtils.validatePrayerSchedule(dto)
            if (errors.isNotEmpty()) {
                errView.text = errors.first()
            } else {
                errView.text = ""
                dbHelper.upsertScheduleDirect(dto)
                onDataChanged()
                Toast.makeText(context, "Jadwal sholat $dateVal diperbarui!", Toast.LENGTH_SHORT).show()
            }
        }
        form.addView(btnSave, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dp()
        })
        return form
    }

    private fun buildAnnouncementsTab(onReloadTab: () -> Unit): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4.dp(), 4.dp(), 4.dp(), 12.dp())
        }

        val currentEdit = editingAnnouncement
        val etTitle = makeField(
            if (currentEdit != null) "Edit Judul Pengumuman" else "Judul Pengumuman Baru",
            currentEdit?.title.orEmpty()
        )
        val etBody = makeField(
            if (currentEdit != null) "Edit Isi Pengumuman" else "Isi Pengumuman (Running Text / Kartu)",
            currentEdit?.body.orEmpty(),
            InputType.TYPE_CLASS_TEXT,
            EditorInfo.IME_ACTION_DONE
        )
        val cbCardMode = makeCheckbox(
            "Tampilkan sebagai Kartu Overlay (kosongkan untuk Running Text merah)",
            currentEdit?.displayMode == "CARD"
        )

        val btnSaveAnn = makeInteractiveButton(
            if (currentEdit != null) "Simpan Perubahan Pengumuman" else "Tambah Pengumuman",
            if (currentEdit != null) Color.rgb(21, 122, 60) else Color.rgb(11, 116, 229),
            13f
        ) {
            val body = etBody.second.text.toString().trim()
            if (body.isBlank()) {
                Toast.makeText(context, "Isi pengumuman tidak boleh kosong.", Toast.LENGTH_SHORT).show()
                return@makeInteractiveButton
            }
            val titleVal = etTitle.second.text.toString().trim().ifBlank { "Informasi Masjid" }
            val modeVal = if (cbCardMode.isChecked) "CARD" else "TICKER"
            val dto = if (currentEdit != null) {
                currentEdit.copy(title = titleVal, body = body, displayMode = modeVal)
            } else {
                AnnouncementDto(
                    id = "ann_tv_${UUID.randomUUID().toString().take(8)}",
                    title = titleVal,
                    body = body,
                    isActive = true,
                    displayMode = modeVal
                )
            }
            dbHelper.upsertAnnouncementDirect(dto)
            editingAnnouncement = null
            onDataChanged()
            Toast.makeText(context, if (currentEdit != null) "Pengumuman diperbarui!" else "Pengumuman ditambahkan!", Toast.LENGTH_SHORT).show()
            onReloadTab()
        }

        val btnTestForm = makeInteractiveButton("Uji Tampil di Layar TV", Color.rgb(217, 119, 6), 13f) {
            val body = etBody.second.text.toString().trim()
            if (body.isBlank()) {
                Toast.makeText(context, "Ketik isi pengumuman terlebih dahulu untuk diuji.", Toast.LENGTH_SHORT).show()
                return@makeInteractiveButton
            }
            val titleVal = etTitle.second.text.toString().trim().ifBlank { "Informasi Masjid" }
            val modeVal = if (cbCardMode.isChecked) "CARD" else "TICKER"
            onPreviewDismiss()
            onTestAnnouncement(titleVal, body, modeVal)
        }

        wrapper.addView(etTitle.first)
        wrapper.addView(etBody.first)
        wrapper.addView(cbCardMode)

        val formBtnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 6.dp(), 0, 12.dp())
            addView(btnSaveAnn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
            addView(btnTestForm, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (currentEdit != null) marginEnd = 6.dp()
            })
            if (currentEdit != null) {
                addView(makeInteractiveButton("Batal Edit", Color.rgb(71, 85, 105), 13f) {
                    editingAnnouncement = null
                    onReloadTab()
                })
            }
        }
        wrapper.addView(formBtnRow)

        wrapper.addView(TextView(context).apply {
            text = "Daftar Pengumuman Tersimpan (Edit / Uji / Aktif / Hapus):"
            textSize = 14f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 8.dp())
        })

        val list = dbHelper.getAllAnnouncements()
        if (list.isEmpty()) {
            wrapper.addView(TextView(context).apply {
                text = "Belum ada pengumuman."
                setTextColor(Color.LTGRAY)
            })
        } else {
            list.forEach { ann ->
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
                    background = roundedBg(Color.rgb(30, 41, 59), 10f.dpF())
                }
                card.addView(TextView(context).apply {
                    text = "${ann.title} [${if (ann.displayMode == "CARD") "Kartu" else "Running Text"}]"
                    setTextColor(Color.WHITE)
                    setTypeface(null, Typeface.BOLD)
                    textSize = 13f
                })
                card.addView(TextView(context).apply {
                    text = ann.body
                    setTextColor(Color.rgb(203, 213, 225))
                    textSize = 12f
                    setPadding(0, 2.dp(), 0, 8.dp())
                })

                val btnEdit = makeInteractiveButton("Edit", Color.rgb(11, 104, 199), 11f) {
                    editingAnnouncement = ann
                    onReloadTab()
                }
                val btnTest = makeInteractiveButton("Uji", Color.rgb(217, 119, 6), 11f) {
                    onPreviewDismiss()
                    onTestAnnouncement(ann.title, ann.body, ann.displayMode)
                }
                val btnToggle = makeInteractiveButton(
                    if (ann.isActive) "Aktif" else "Off",
                    if (ann.isActive) Color.rgb(21, 122, 60) else Color.rgb(100, 116, 139),
                    11f
                ) {
                    dbHelper.upsertAnnouncementDirect(ann.copy(isActive = !ann.isActive))
                    onDataChanged()
                    onReloadTab()
                }
                val btnDel = makeInteractiveButton("Hapus", Color.rgb(185, 28, 28), 11f) {
                    if (editingAnnouncement?.id == ann.id) editingAnnouncement = null
                    dbHelper.deleteAnnouncementDirect(ann.id)
                    onDataChanged()
                    onReloadTab()
                }
                val actionsScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
                val actionsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                listOf(btnEdit, btnTest, btnToggle, btnDel).forEachIndexed { bIdx, b ->
                    actionsRow.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        if (bIdx < 3) marginEnd = 6.dp()
                    })
                }
                actionsScroll.addView(actionsRow)
                card.addView(actionsScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                wrapper.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8.dp() })
            }
        }
        return wrapper
    }

    private fun buildPostersTab(onReloadTab: () -> Unit): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4.dp(), 4.dp(), 4.dp(), 12.dp())
        }

        val settings = dbHelper.getSettings()
        var selectedTransition = settings.slideTransitionStyle

        // Slide Interval & Transition Style Box
        val slideCfgBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
            background = roundedBg(Color.rgb(24, 36, 58), 12f.dpF(), Color.argb(85, 250, 204, 21), 1.dp())
        }
        slideCfgBox.addView(TextView(context).apply {
            text = "Pengaturan Jadwal Tayang & Style Transisi Slide (JPEG/PNG/WebP/MP4)"
            textSize = 13f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 6.dp())
        })

        val etInterval = makeField("Tiap Berapa Menit Poster Berjalan (0 = terus-menerus, mis. 5 / 10 / 15)", settings.posterIntervalMinutes.toString(), InputType.TYPE_CLASS_NUMBER)
        slideCfgBox.addView(etInterval.first)
        val intervalPresetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 8.dp())
            listOf("0 (Terus)" to "0", "5 mnt" to "5", "10 mnt" to "10", "15 mnt" to "15").forEachIndexed { i, (lbl, v) ->
                addView(makeInteractiveButton(lbl, Color.rgb(51, 65, 85), 11f) { etInterval.second.setText(v) },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i < 3) marginEnd = 5.dp() })
            }
        }
        slideCfgBox.addView(intervalPresetRow)

        val etSlideDur = makeField("Durasi Tayang per Slide (detik, ketik custom atau pilih preset)", settings.defaultSlideDurationSec.toString(), InputType.TYPE_CLASS_NUMBER)
        slideCfgBox.addView(etSlideDur.first)
        val slideDurPresetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 8.dp())
            listOf("5 dtk" to "5", "10 dtk" to "10", "20 dtk" to "20", "30 dtk" to "30").forEachIndexed { i, (lbl, v) ->
                addView(makeInteractiveButton(lbl, Color.rgb(51, 65, 85), 11f) { etSlideDur.second.setText(v) },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i < 3) marginEnd = 5.dp() })
            }
        }
        slideCfgBox.addView(slideDurPresetRow)

        slideCfgBox.addView(TextView(context).apply {
            text = "Style Transisi Slide:"
            textSize = 12f
            setTextColor(Color.rgb(186, 204, 226))
            setPadding(0, 2.dp(), 0, 4.dp())
        })
        val transOptions = listOf(
            "FADE" to "Fade Halus",
            "SLIDE_LEFT" to "Geser Kiri",
            "SLIDE_UP" to "Geser Atas",
            "ZOOM" to "Zoom",
            "FLIP" to "Flip 3D"
        )
        val transScroll = HorizontalScrollView(context).apply { isFillViewport = true; isHorizontalScrollBarEnabled = false }
        val transRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val transBtns = mutableListOf<Pair<String, Button>>()
        fun refreshTransBtns() {
            transBtns.forEach { (code, btn) ->
                btn.background = if (selectedTransition == code) {
                    roundedBg(Color.rgb(21, 122, 60), 8f.dpF(), Color.rgb(250, 204, 21), 2.dp())
                } else {
                    makeInteractiveBg(Color.rgb(38, 54, 82), 8f.dpF())
                }
            }
        }
        transOptions.forEachIndexed { idx, (code, label) ->
            val btn = makeInteractiveButton(label, Color.rgb(38, 54, 82), 11f) {
                selectedTransition = code
                refreshTransBtns()
            }
            transBtns.add(code to btn)
            transRow.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (idx < transOptions.lastIndex) marginEnd = 6.dp()
            })
        }
        refreshTransBtns()
        transScroll.addView(transRow)
        slideCfgBox.addView(transScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val cfgBtnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8.dp(), 0, 0)
            addView(makeInteractiveButton("Simpan Pengaturan Slide", Color.rgb(21, 122, 60), 12f) {
                val intervalVal = (etInterval.second.text.toString().toIntOrNull() ?: 0).coerceIn(0, 240)
                val durVal = (etSlideDur.second.text.toString().toIntOrNull() ?: 10).coerceIn(3, 300)
                dbHelper.saveSettingsDirect(dbHelper.getSettings().copy(
                    defaultSlideDurationSec = durVal,
                    posterIntervalMinutes = intervalVal,
                    slideTransitionStyle = selectedTransition
                ))
                // Apply new slide duration to all existing poster slides so it takes effect immediately
                dbHelper.getAllPlaylists().forEach { item ->
                    dbHelper.updatePlaylistDirect(item.copy(durationSec = durVal))
                }
                onDataChanged()
                Toast.makeText(context, "Durasi slide ($durVal dtk), interval & transisi disimpan!", Toast.LENGTH_SHORT).show()
                onReloadTab()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
            addView(makeInteractiveButton("Uji Slide Poster Sekarang", Color.rgb(217, 119, 6), 12f) {
                onPreviewDismiss()
                onTestPoster(0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        slideCfgBox.addView(cfgBtnRow)
        wrapper.addView(slideCfgBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 10.dp()
        })

        val btnPick = makeInteractiveButton("+ Tambah Poster / Video (JPG, PNG, WebP, MP4)", Color.rgb(11, 116, 229), 13f) {
            onPickPosterFile { onReloadTab() }
        }
        wrapper.addView(btnPick, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Display Camera Output Poster & Live Display Adjustment Box
        val camList = onGetCameraList()
        val camBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
            background = roundedBg(Color.rgb(20, 34, 54), 12f.dpF(), Color.argb(95, 56, 189, 248), 1.dp())
        }
        camBox.addView(TextView(context).apply {
            text = "Display Camera Output Poster & Adjustment Display (USB Webcam / HDMI Capture)"
            textSize = 13f
            setTextColor(Color.rgb(56, 189, 248))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 4.dp())
        })
        val currentCamLabel = if (camList.isEmpty()) {
            "Kamera belum terdeteksi (sambungkan USB Webcam / HDMI Capture ke TV Box)"
        } else {
            val idx = settings.cameraIdIndex.coerceIn(0, camList.lastIndex)
            "Sumber Aktif: ${camList[idx]} (Total ${camList.size} kamera)"
        }
        camBox.addView(TextView(context).apply {
            text = currentCamLabel
            textSize = 11.5f
            setTextColor(Color.rgb(190, 224, 255))
            setPadding(0, 0, 0, 6.dp())
        })

        fun updateCameraSetting(transform: (MosqueSettingsDto) -> MosqueSettingsDto) {
            val updated = transform(dbHelper.getSettings())
            dbHelper.saveSettingsDirect(updated)
            onDataChanged()
            onReloadTab()
        }

        val cbCamEnable = makeCheckbox("Aktifkan Live Camera Output di Area Poster", settings.cameraDisplayEnabled).apply {
            setOnCheckedChangeListener { _, isChecked ->
                updateCameraSetting { it.copy(cameraDisplayEnabled = isChecked) }
            }
        }
        camBox.addView(cbCamEnable)

        // Camera Display Mode (Tengah / Full+HF / Full Penuh) + Switch Source
        val camModeScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val camModeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 4.dp(), 0, 6.dp())
        }
        listOf(
            "CENTER_SCREEN" to "Mode: Tengah",
            "FULL_SCREEN" to "Mode: Full+HF",
            "FULL_SCREEN_PURE" to "Mode: Full Penuh"
        ).forEach { (modeCode, label) ->
            val isSel = settings.cameraDisplayMode == modeCode
            camModeRow.addView(
                makeInteractiveButton(label, if (isSel) Color.rgb(21, 122, 60) else Color.rgb(38, 54, 82), 11f) {
                    updateCameraSetting { it.copy(cameraDisplayMode = modeCode) }
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = 6.dp() }
            )
        }
        if (camList.size > 1) {
            camModeRow.addView(makeInteractiveButton("Ganti Kamera", Color.rgb(11, 104, 199), 11f) {
                updateCameraSetting { it.copy(cameraIdIndex = (it.cameraIdIndex + 1) % camList.size) }
            })
        }
        camModeScroll.addView(camModeRow)
        camBox.addView(camModeScroll)

        // Display Adjustment Status Summary
        camBox.addView(TextView(context).apply {
            text = "Adjustment: Zoom ${settings.cameraZoomPercent}% • Geser X:${settings.cameraOffsetX} Y:${settings.cameraOffsetY} • Rotasi ${settings.cameraRotation}° • Mirror: ${if (settings.cameraMirror) "ON" else "OFF"} • Cerah:${settings.cameraBrightness} • Kontras:${settings.cameraContrast}%"
            textSize = 11.5f
            setTextColor(Color.rgb(250, 204, 21))
            setPadding(0, 2.dp(), 0, 6.dp())
        })

        // Adjustment Controls Row 1: Zoom, Offset X, Offset Y
        val adjScroll1 = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val adjRow1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 6.dp())
        }
        listOf(
            "Zoom -" to { updateCameraSetting { it.copy(cameraZoomPercent = (it.cameraZoomPercent - 10).coerceAtLeast(50)) } },
            "Zoom +" to { updateCameraSetting { it.copy(cameraZoomPercent = (it.cameraZoomPercent + 10).coerceAtMost(200)) } },
            "◀ X-" to { updateCameraSetting { it.copy(cameraOffsetX = (it.cameraOffsetX - 20).coerceAtLeast(-300)) } },
            "X+ ▶" to { updateCameraSetting { it.copy(cameraOffsetX = (it.cameraOffsetX + 20).coerceAtMost(300)) } },
            "▲ Y-" to { updateCameraSetting { it.copy(cameraOffsetY = (it.cameraOffsetY - 20).coerceAtLeast(-300)) } },
            "Y+ ▼" to { updateCameraSetting { it.copy(cameraOffsetY = (it.cameraOffsetY + 20).coerceAtMost(300)) } }
        ).forEachIndexed { idx, (lbl, act) ->
            adjRow1.addView(
                makeInteractiveButton(lbl, Color.rgb(51, 65, 85), 11f, act),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (idx < 5) marginEnd = 6.dp()
                }
            )
        }
        adjScroll1.addView(adjRow1)
        camBox.addView(adjScroll1)

        // Adjustment Controls Row 2: Rotation, Mirror, Brightness, Contrast
        val adjScroll2 = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val adjRow2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 6.dp())
        }
        listOf(
            "Putar 90°" to { updateCameraSetting { it.copy(cameraRotation = (it.cameraRotation + 90) % 360) } },
            (if (settings.cameraMirror) "Mirror: ON" else "Mirror: OFF") to { updateCameraSetting { it.copy(cameraMirror = !it.cameraMirror) } },
            "Cerah -" to { updateCameraSetting { it.copy(cameraBrightness = (it.cameraBrightness - 5).coerceAtLeast(-50)) } },
            "Cerah +" to { updateCameraSetting { it.copy(cameraBrightness = (it.cameraBrightness + 5).coerceAtMost(50)) } },
            "Kontras -" to { updateCameraSetting { it.copy(cameraContrast = (it.cameraContrast - 10).coerceAtLeast(50)) } },
            "Kontras +" to { updateCameraSetting { it.copy(cameraContrast = (it.cameraContrast + 10).coerceAtMost(200)) } }
        ).forEachIndexed { idx, (lbl, act) ->
            adjRow2.addView(
                makeInteractiveButton(lbl, Color.rgb(51, 65, 85), 11f, act),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (idx < 5) marginEnd = 6.dp()
                }
            )
        }
        adjScroll2.addView(adjRow2)
        camBox.addView(adjScroll2)

        val camActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(makeInteractiveButton("Preview Kamera di Layar TV", Color.rgb(11, 104, 199), 11.5f) {
                if (!dbHelper.getSettings().cameraDisplayEnabled) {
                    dbHelper.saveSettingsDirect(dbHelper.getSettings().copy(cameraDisplayEnabled = true))
                    onDataChanged()
                }
                onPreviewDismiss()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6.dp() })
            addView(makeInteractiveButton("Reset Adjustment", Color.rgb(185, 28, 28), 11.5f) {
                updateCameraSetting {
                    it.copy(
                        cameraZoomPercent = 100,
                        cameraOffsetX = 0,
                        cameraOffsetY = 0,
                        cameraRotation = 0,
                        cameraMirror = false,
                        cameraBrightness = 0,
                        cameraContrast = 100
                    )
                }
                Toast.makeText(context, "Adjustment display kamera direset ke default.", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        camBox.addView(camActionRow)
        wrapper.addView(camBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dp()
        })

        // Info ukuran ideal untuk 3 mode slide (Full Penuh Tanpa Header/Footer, Maksimal Tengah, Screen Tengah)
        wrapper.addView(TextView(context).apply {
            text = "Info Ukuran Ideal Slide:\n" +
                "• Full Screen Tanpa Header & Footer: 1920 × 1080 px (16:9 penuh layar TV)\n" +
                "• Maksimal Full Tengah (Header & Footer tampil): 1920 × 650 px (rasio ~3:1)\n" +
                "• Screen Tengah (Utuh + Latar Blur): 1080 × 1080 (1:1), 1080 × 1350 (4:5), atau 1280 × 720 (16:9)"
            textSize = 11.5f
            setTextColor(Color.rgb(190, 214, 240))
            setPadding(10.dp(), 8.dp(), 10.dp(), 8.dp())
            background = roundedBg(Color.rgb(22, 34, 54), 10f.dpF(), Color.argb(65, 147, 197, 253), 1.dp())
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dp()
            bottomMargin = 10.dp()
        })

        val mediaMap = dbHelper.getAllMediaAssets().associateBy { it.id }
        val playlists = dbHelper.getAllPlaylists().sortedBy { it.sortOrder }

        if (playlists.isEmpty()) {
            wrapper.addView(TextView(context).apply {
                text = "Belum ada slide poster/gambar. Layar TV menampilkan wallpaper masjid bawaan."
                setTextColor(Color.LTGRAY)
                textSize = 13f
            })
        } else {
            playlists.forEachIndexed { idx, pl ->
                val media = mediaMap[pl.mediaId]
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
                    background = roundedBg(Color.rgb(30, 41, 59), 10f.dpF())
                }

                val typeTag = if (media?.mediaType == "VIDEO") "MP4" else "GAMBAR"
                val sizeKb = (media?.sizeBytes ?: 0L) / 1024
                val fitLabel = when (pl.displayFitMode) {
                    "FULL_SCREEN_PURE" -> "Full Screen Tanpa Header & Footer"
                    "FULL_SCREEN" -> "Maksimal Full Tengah"
                    else -> "Screen Tengah"
                }
                val fitBtnText = when (pl.displayFitMode) {
                    "FULL_SCREEN_PURE" -> "Full Penuh"
                    "FULL_SCREEN" -> "Full+HF"
                    else -> "Tengah"
                }
                val fitBtnColor = when (pl.displayFitMode) {
                    "FULL_SCREEN_PURE" -> Color.rgb(124, 58, 237)
                    "FULL_SCREEN" -> Color.rgb(11, 104, 199)
                    else -> Color.rgb(13, 115, 119)
                }
                card.addView(TextView(context).apply {
                    text = "#${idx + 1} [$typeTag] ${media?.originalName ?: pl.mediaId}"
                    setTextColor(Color.WHITE)
                    setTypeface(null, Typeface.BOLD)
                    textSize = 13f
                })
                card.addView(TextView(context).apply {
                    text = "Durasi: ${pl.durationSec} dtk • Mode: $fitLabel • ${sizeKb} KB"
                    setTextColor(Color.rgb(203, 213, 225))
                    textSize = 12f
                    setPadding(0, 2.dp(), 0, 8.dp())
                })

                val btnFitMode = makeInteractiveButton(fitBtnText, fitBtnColor, 11f) {
                    val nextMode = when (pl.displayFitMode) {
                        "CENTER_SCREEN" -> "FULL_SCREEN"
                        "FULL_SCREEN" -> "FULL_SCREEN_PURE"
                        else -> "CENTER_SCREEN"
                    }
                    dbHelper.updatePlaylistDirect(pl.copy(displayFitMode = nextMode))
                    onDataChanged()
                    onReloadTab()
                }
                val btnTestSlide = makeInteractiveButton("Uji", Color.rgb(217, 119, 6), 11f) {
                    onPreviewDismiss()
                    onTestPoster(idx)
                }
                val btnMinus = makeInteractiveButton("-5d", Color.rgb(51, 65, 85), 11f) {
                    dbHelper.updatePlaylistDirect(pl.copy(durationSec = (pl.durationSec - 5).coerceAtLeast(3)))
                    onDataChanged()
                    onReloadTab()
                }
                val btnPlus = makeInteractiveButton("+5d", Color.rgb(51, 65, 85), 11f) {
                    dbHelper.updatePlaylistDirect(pl.copy(durationSec = (pl.durationSec + 5).coerceAtMost(300)))
                    onDataChanged()
                    onReloadTab()
                }
                val btnUp = makeInteractiveButton("↑", Color.rgb(51, 65, 85), 12f) {
                    if (idx > 0) {
                        val prev = playlists[idx - 1]
                        dbHelper.updatePlaylistDirect(pl.copy(sortOrder = prev.sortOrder))
                        dbHelper.updatePlaylistDirect(prev.copy(sortOrder = pl.sortOrder))
                        onDataChanged()
                        onReloadTab()
                    }
                }
                val btnDown = makeInteractiveButton("↓", Color.rgb(51, 65, 85), 12f) {
                    if (idx < playlists.lastIndex) {
                        val next = playlists[idx + 1]
                        dbHelper.updatePlaylistDirect(pl.copy(sortOrder = next.sortOrder))
                        dbHelper.updatePlaylistDirect(next.copy(sortOrder = pl.sortOrder))
                        onDataChanged()
                        onReloadTab()
                    }
                }
                val btnToggle = makeInteractiveButton(
                    if (pl.isActive) "Aktif" else "Off",
                    if (pl.isActive) Color.rgb(21, 122, 60) else Color.rgb(100, 116, 139),
                    11f
                ) {
                    dbHelper.updatePlaylistDirect(pl.copy(isActive = !pl.isActive))
                    onDataChanged()
                    onReloadTab()
                }
                val btnDel = makeInteractiveButton("Hapus", Color.rgb(185, 28, 28), 11f) {
                    dbHelper.deletePosterSlideDirect(pl.id, pl.mediaId)
                    onDataChanged()
                    onReloadTab()
                }

                val actionsScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
                val actionsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                listOf(btnFitMode, btnTestSlide, btnMinus, btnPlus, btnUp, btnDown, btnToggle, btnDel).forEachIndexed { bIdx, b ->
                    actionsRow.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        if (bIdx < 7) marginEnd = 6.dp()
                    })
                }
                actionsScroll.addView(actionsRow)
                card.addView(actionsScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                wrapper.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 8.dp()
                })
            }
        }
        return wrapper
    }

    private fun buildConnectionQrTab(isWide: Boolean, onReloadTab: () -> Unit): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4.dp(), 4.dp(), 4.dp(), 12.dp())
        }

        val hotspotState = onGetHotspotState()
        if (hotspotState.isActive) {
            selectedConnModel = ConnectionMethod.TV_HOTSPOT
        }

        // Model Switcher: Model 1 (HP Hotspot / Wi-Fi LAN) vs Model 2 (TV sebagai Hotspot)
        wrapper.addView(TextView(context).apply {
            text = "Pilih Model Koneksi HP Admin ke TV (Offline)"
            textSize = 13f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 6.dp())
        })

        val btnModel1 = makeInteractiveButton(
            "Model 1: HP sebagai Hotspot / Wi-Fi Lokal",
            if (selectedConnModel != ConnectionMethod.TV_HOTSPOT) Color.rgb(21, 122, 60) else Color.rgb(38, 54, 82),
            12f
        ) {
            selectedConnModel = ConnectionMethod.HOTSPOT
            if (onGetHotspotState().isActive) onStopTvHotspot()
            onReloadTab()
        }

        val btnModel2 = makeInteractiveButton(
            "Model 2: TV sebagai Hotspot (Auto-Connect HP)",
            if (selectedConnModel == ConnectionMethod.TV_HOTSPOT) Color.rgb(11, 104, 199) else Color.rgb(38, 54, 82),
            12f
        ) {
            selectedConnModel = ConnectionMethod.TV_HOTSPOT
            onReloadTab()
        }

        wrapper.addView(makeResponsiveRow(btnModel1, btnModel2, isWide).apply {
            setPadding(0, 0, 0, 10.dp())
        })

        val isTvHotspotModel = selectedConnModel == ConnectionMethod.TV_HOTSPOT
        val payload = onBuildPairingPayload(
            selectedConnModel,
            if (isTvHotspotModel && hotspotState.isActive) hotspotState.ssid else null,
            if (isTvHotspotModel && hotspotState.isActive) hotspotState.password else null
        )
        val qrJson = json.encodeToString(payload)
        val qrBitmap = QrCodeGenerator.generate(qrJson, 380)

        val contentRow = LinearLayout(context).apply {
            orientation = if (isWide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
            setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
            background = roundedBg(Color.rgb(30, 41, 59), 14f.dpF(), Color.argb(80, 255, 255, 255), 1.dp())
        }

        // Left: QR Code + Short Pairing Code
        val qrSize = if (isWide) 195.dp() else 165.dp()
        val qrCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
            background = roundedBg(Color.WHITE, 14f.dpF())
        }
        qrCol.addView(ImageView(context).apply {
            setImageBitmap(qrBitmap)
        }, LinearLayout.LayoutParams(qrSize, qrSize))

        val formattedCode = payload.pairingCode.chunked(3).joinToString("-")
        qrCol.addView(TextView(context).apply {
            text = "Kode Pairing: $formattedCode"
            textSize = 14f
            setTextColor(Color.rgb(15, 23, 42))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 8.dp(), 0, 0)
        })
        contentRow.addView(qrCol)

        // Right: Status, Hotspot Controls, and Instructions
        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            if (isWide) setPadding(20.dp(), 0, 0, 0) else setPadding(0, 14.dp(), 0, 0)
        }

        if (isTvHotspotModel) {
            infoCol.addView(TextView(context).apply {
                text = "Model 2 — TV Box sebagai Hotspot"
                textSize = 17f
                setTextColor(Color.rgb(96, 165, 250))
                setTypeface(null, Typeface.BOLD)
            })

            if (hotspotState.isActive) {
                infoCol.addView(TextView(context).apply {
                    text = "\nStatus: HOTSPOT TV AKTIF\nSSID Wi-Fi : ${hotspotState.ssid}\nPassword   : ${hotspotState.password}\nAlamat TV  : http://${payload.hostIp}:${payload.port}\nKode Cepat : $formattedCode\n\nScan QR di samping dari aplikasi HP Admin agar HP otomatis terhubung ke Wi-Fi Hotspot TV & langsung pairing!"
                    textSize = 13f
                    setTextColor(Color.WHITE)
                })
                val btnStop = makeInteractiveButton("Matikan Hotspot TV", Color.rgb(185, 28, 28), 13f) {
                    onStopTvHotspot()
                    onReloadTab()
                }
                infoCol.addView(btnStop, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = 10.dp()
                })
            } else {
                infoCol.addView(TextView(context).apply {
                    text = "\nAktifkan Hotspot TV agar TV Box memancarkan Wi-Fi lokal sendiri tanpa router/internet. Setelah aktif, QR Code otomatis berisi SSID & Password untuk auto-connect HP Admin."
                    textSize = 13f
                    setTextColor(Color.rgb(203, 213, 225))
                })
                if (!hotspotState.errorMessage.isNullOrBlank()) {
                    infoCol.addView(TextView(context).apply {
                        text = "\nCatatan: ${hotspotState.errorMessage}"
                        textSize = 12f
                        setTextColor(Color.rgb(252, 165, 165))
                    })
                }
                val btnStart = makeInteractiveButton("Aktifkan Hotspot TV Sekarang", Color.rgb(11, 104, 199), 13f) {
                    onStartTvHotspot { onReloadTab() }
                }
                infoCol.addView(btnStart, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = 10.dp()
                })
            }
        } else {
            infoCol.addView(TextView(context).apply {
                text = "Model 1 — HP sebagai Hotspot / Wi-Fi Lokal"
                textSize = 17f
                setTextColor(Color.rgb(134, 239, 172))
                setTypeface(null, Typeface.BOLD)
            })
            infoCol.addView(TextView(context).apply {
                text = "\nNama TV    : ${payload.tvName}\nAlamat TV  : http://${payload.hostIp}:${payload.port}\nKode Cepat : $formattedCode\n\nCara Hubungkan:\n1. Nyalakan Hotspot di HP Admin (atau pakai Wi-Fi router lokal yang sama).\n2. Sambungkan Wi-Fi TV Box ke Hotspot HP tersebut.\n3. Buka HP Admin → Scan QR di samping (atau masukkan IP & Kode Cepat)."
                textSize = 13f
                setTextColor(Color.WHITE)
            })
        }

        val actionRow = makeResponsiveRow(
            makeInteractiveButton("Muat Ulang QR & Kode", Color.rgb(21, 122, 60), 12f) { onReloadTab() },
            makeInteractiveButton("Pengaturan Wi-Fi TV", Color.rgb(51, 65, 85), 12f) { onOpenWifiSettings() },
            isWide
        )
        infoCol.addView(actionRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dp()
        })

        val infoLp = if (isWide) {
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        contentRow.addView(infoCol, infoLp)
        wrapper.addView(contentRow)

        // Bluetooth Section (Model 3 / Bluetooth TV Pairing)
        val btBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
            background = roundedBg(Color.rgb(24, 36, 58), 14f.dpF(), Color.argb(90, 96, 165, 250), 1.dp())
        }
        val btName = onGetBluetoothName()
        btBox.addView(TextView(context).apply {
            text = "Koneksi Bluetooth TV (Pilih Nama Bluetooth dari HP Admin)"
            textSize = 14f
            setTextColor(Color.rgb(147, 197, 253))
            setTypeface(null, Typeface.BOLD)
        })
        btBox.addView(TextView(context).apply {
            text = "Nama Bluetooth TV saat ini: $btName\nAktifkan visibilitas lalu pasangkan (pair) dari Pengaturan Bluetooth HP, kemudian pilih nama Bluetooth TV ini di aplikasi HP Admin."
            textSize = 12f
            setTextColor(Color.rgb(203, 213, 225))
            setPadding(0, 4.dp(), 0, 8.dp())
        })
        val btBtnRow = makeResponsiveRow(
            makeInteractiveButton("Set Nama BT: Jam Sholat", Color.rgb(11, 104, 199), 12f) {
                onSetBluetoothFriendlyName()
                onReloadTab()
            },
            makeInteractiveButton("Buat Bluetooth Terlihat (300 dtk)", Color.rgb(21, 122, 60), 12f) {
                onMakeBluetoothDiscoverable()
            },
            isWide
        )
        btBox.addView(btBtnRow)
        wrapper.addView(btBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dp()
        })

        return wrapper
    }

    private fun buildSupportTab(isWide: Boolean): View {
        val layout = LinearLayout(context).apply {
            orientation = if (isWide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
            setPadding(10.dp(), 12.dp(), 10.dp(), 12.dp())
        }

        val qrSize = if (isWide) 190.dp() else 160.dp()
        val waQrBitmap = QrCodeGenerator.generate(AppSupportInfo.SUPPORT_WHATSAPP_URL, 360)
        val qrCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(14.dp(), 14.dp(), 14.dp(), 14.dp())
            background = roundedBg(Color.WHITE, 14f.dpF())
        }
        qrCol.addView(ImageView(context).apply {
            setImageBitmap(waQrBitmap)
        }, LinearLayout.LayoutParams(qrSize, qrSize))
        qrCol.addView(TextView(context).apply {
            text = "Scan QR WhatsApp Support"
            textSize = 12f
            setTextColor(Color.rgb(22, 33, 51))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 6.dp(), 0, 0)
        })
        layout.addView(qrCol)

        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            if (isWide) setPadding(24.dp(), 0, 0, 0) else setPadding(0, 16.dp(), 0, 0)
        }
        infoCol.addView(TextView(context).apply {
            text = "Support & Donasi Pengembangan Sistem"
            textSize = if (isWide) 20f else 17f
            setTextColor(Color.rgb(250, 204, 21))
            setTypeface(null, Typeface.BOLD)
        })
        infoCol.addView(TextView(context).apply {
            text = "\nSistem Masjid Digital ini dikembangkan secara offline-first untuk membantu operasional masjid agar lebih modern, stabil, dan mudah dikelola.\n\nDukungan & donasi pengembangan sistem, masukan fitur, atau bantuan teknis dapat menghubungi pengembang melalui:"
            textSize = 14f
            setTextColor(Color.rgb(226, 232, 240))
        })
        infoCol.addView(TextView(context).apply {
            text = "\nWhatsApp : ${AppSupportInfo.SUPPORT_WHATSAPP_DISPLAY}\nEmail    : ${AppSupportInfo.SUPPORT_EMAIL}\nCopyright: ${AppSupportInfo.COPYRIGHT_TEXT}"
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        })
        infoCol.addView(TextView(context).apply {
            text = "\nJazakumullahu khairan katsiran atas dukungan dan doa Anda."
            textSize = 13f
            setTextColor(Color.rgb(134, 239, 172))
        })

        val infoLp = if (isWide) {
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        layout.addView(infoCol, infoLp)
        return layout
    }

    private fun makeField(
        label: String,
        initialValue: String,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        imeAction: Int = EditorInfo.IME_ACTION_NEXT
    ): Pair<View, EditText> {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 3.dp(), 0, 6.dp())
        }
        box.addView(TextView(context).apply {
            text = label
            textSize = 12f
            setTextColor(Color.rgb(186, 204, 226))
        })
        val et = EditText(context).apply {
            setText(initialValue)
            this.inputType = inputType
            this.imeOptions = imeAction
            isSingleLine = true
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(12.dp(), 9.dp(), 12.dp(), 9.dp())
            background = makeFieldBg()
            setOnClickListener {
                requestFocus()
                setSelection(text?.length ?: 0)
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
            }
        }
        box.addView(et, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return box to et
    }

    private fun makeCheckbox(label: String, checked: Boolean): CheckBox {
        return CheckBox(context).apply {
            text = label
            isChecked = checked
            isFocusable = true
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(6.dp(), 6.dp(), 6.dp(), 6.dp())
            background = makeInteractiveBg(Color.TRANSPARENT, 8f.dpF())
        }
    }

    private fun buildPrdHtmlTab(): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4.dp(), 4.dp(), 4.dp(), 8.dp())
        }

        val dm = context.resources.displayMetrics
        val webHeightPx = (dm.heightPixels * 0.56f).toInt().coerceAtLeast(320.dp())

        val prdWebView = WebView(context).apply {
            setBackgroundColor(Color.rgb(15, 23, 42))
            settings.allowFileAccess = true
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            webViewClient = WebViewClient()
            isFocusable = true
            isFocusableInTouchMode = true
            loadUrl("file:///android_asset/display/prd.html")
        }

        val ctrlRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 8.dp())
            addView(TextView(context).apply {
                text = "Dokumen PRD Sistem (HTML Offline)"
                textSize = 13f
                setTextColor(Color.rgb(250, 204, 21))
                setTypeface(null, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(makeInteractiveButton("▲ Gulir Atas", Color.rgb(51, 65, 85), 11f) {
                prdWebView.pageUp(false)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = 6.dp() })
            addView(makeInteractiveButton("▼ Gulir Bawah", Color.rgb(11, 104, 199), 11f) {
                prdWebView.pageDown(false)
            })
        }
        wrapper.addView(ctrlRow)

        val webFrame = FrameLayout(context).apply {
            background = roundedBg(Color.rgb(15, 23, 42), 12f.dpF(), Color.argb(90, 148, 163, 184), 1.dp())
            setPadding(2.dp(), 2.dp(), 2.dp(), 2.dp())
            addView(prdWebView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, webHeightPx))
        }
        wrapper.addView(webFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        return wrapper
    }

    private fun makeResponsiveRow(left: View, right: View, isWide: Boolean): View {
        return LinearLayout(context).apply {
            orientation = if (isWide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (isWide) {
                addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 10.dp() })
                addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            } else {
                addView(left, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(right, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
    }

    private fun makeInteractiveButton(label: String, baseColor: Int, textSizeSp: Float, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            textSize = textSizeSp
            isAllCaps = false
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 36.dp()
            minimumHeight = 36.dp()
            maxLines = 2
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(12.dp(), 7.dp(), 12.dp(), 7.dp())
            background = makeInteractiveBg(baseColor, 10f.dpF())
            setOnClickListener { onClick() }
            // Smooth mouse hover visual cue
            setOnHoverListener { v, event ->
                when (event.action) {
                    MotionEvent.ACTION_HOVER_ENTER -> v.alpha = 0.88f
                    MotionEvent.ACTION_HOVER_EXIT -> v.alpha = 1.0f
                }
                false
            }
        }
    }

    private fun makeInteractiveBg(baseColor: Int, radius: Float): Drawable {
        val focused = roundedBg(baseColor, radius, Color.rgb(250, 204, 21), 2.dp())
        val pressed = roundedBg(darken(baseColor), radius, Color.WHITE, 2.dp())
        val hovered = roundedBg(lighten(baseColor), radius, Color.argb(180, 250, 204, 21), 2.dp())
        val normal = roundedBg(baseColor, radius, Color.argb(45, 255, 255, 255), 1.dp())

        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_hovered), hovered)
            addState(intArrayOf(), normal)
        }
    }

    private fun makeFieldBg(): Drawable {
        val focused = roundedBg(Color.rgb(38, 52, 74), 8f.dpF(), Color.rgb(250, 204, 21), 2.dp())
        val normal = roundedBg(Color.rgb(30, 41, 59), 8f.dpF(), Color.argb(85, 255, 255, 255), 1.dp())
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun darken(color: Int): Int {
        if (color == Color.TRANSPARENT) return Color.argb(40, 255, 255, 255)
        return Color.rgb(
            (Color.red(color) * 0.80f).toInt(),
            (Color.green(color) * 0.80f).toInt(),
            (Color.blue(color) * 0.80f).toInt()
        )
    }

    private fun lighten(color: Int): Int {
        if (color == Color.TRANSPARENT) return Color.argb(30, 255, 255, 255)
        return Color.rgb(
            minOf(255, Color.red(color) + 22),
            minOf(255, Color.green(color) + 22),
            minOf(255, Color.blue(color) + 22)
        )
    }

    private fun roundedBg(fillColor: Int, radius: Float, strokeColor: Int = Color.TRANSPARENT, strokePx: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = radius
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
    }
}
