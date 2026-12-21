package com.masjiddigital.tv.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.HandlerThread
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.masjiddigital.shared.MosqueSettingsDto

/**
 * Hardware-accelerated Camera2 + TextureView controller for Android TV Box.
 * Supports built-in camera, USB UVC webcams, and USB HDMI capture cards recognized as Android cameras.
 * Supports live display adjustments: Zoom, X/Y Offset, Rotation, Mirror, Brightness, Contrast, and 3 Fit Modes.
 */
class TvCameraPreviewController(
    private val context: Context,
    private val container: FrameLayout
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var textureView: TextureView? = null
    private var statusLabel: TextView? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var activeCameraId: String? = null
    private var currentSettings: MosqueSettingsDto = MosqueSettingsDto()
    private var isActive = false

    fun listAvailableCameras(): List<String> {
        return try {
            cameraManager.cameraIdList.mapIndexed { idx, id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "USB / HDMI External"
                    CameraCharacteristics.LENS_FACING_BACK -> "Belakang"
                    CameraCharacteristics.LENS_FACING_FRONT -> "Depan"
                    else -> "Kamera"
                }
                "Kamera #${idx + 1} ($facing • ID $id)"
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun applySettings(settings: MosqueSettingsDto) {
        currentSettings = settings
        if (!settings.cameraDisplayEnabled) {
            stop()
            return
        }

        container.visibility = View.VISIBLE
        ensureViewsCreated()
        applyLayoutAndTransform(settings)

        val ids = try { cameraManager.cameraIdList } catch (_: Exception) { emptyArray() }
        if (ids.isEmpty()) {
            showStatus("Kamera / USB HDMI Capture tidak terdeteksi pada TV Box.")
            closeCameraOnly()
            return
        }

        val targetId = ids[settings.cameraIdIndex.coerceIn(0, ids.lastIndex)]
        if (isActive && activeCameraId == targetId && cameraDevice != null) {
            hideStatus()
            return
        }

        activeCameraId = targetId
        isActive = true
        val tv = textureView ?: return
        if (tv.isAvailable) {
            openCamera(targetId, tv.surfaceTexture)
        }
    }

    private fun ensureViewsCreated() {
        if (textureView != null) return
        container.removeAllViews()
        container.setBackgroundColor(Color.BLACK)

        val tv = TextureView(context).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    if (isActive && activeCameraId != null) {
                        openCamera(activeCameraId!!, surface)
                    }
                }

                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                    applyLayoutAndTransform(currentSettings)
                }

                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    closeCameraOnly()
                    return true
                }

                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
        }
        textureView = tv
        container.addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        val lbl = TextView(context).apply {
            textSize = 15f
            setTextColor(Color.rgb(250, 204, 21))
            gravity = Gravity.CENTER
            setPadding(24, 16, 24, 16)
            visibility = View.GONE
        }
        statusLabel = lbl
        container.addView(lbl, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    private fun applyLayoutAndTransform(s: MosqueSettingsDto) {
        val tv = textureView ?: return
        val dm = context.resources.displayMetrics
        val lp = (tv.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER)

        when (s.cameraDisplayMode) {
            "FULL_SCREEN_PURE" -> {
                lp.width = FrameLayout.LayoutParams.MATCH_PARENT
                lp.height = FrameLayout.LayoutParams.MATCH_PARENT
                lp.setMargins(0, 0, 0, 0)
            }
            "CENTER_SCREEN" -> {
                val marginH = (dm.widthPixels * 0.04f).toInt()
                val topM = (dm.heightPixels * 0.185f).toInt()
                val botM = (dm.heightPixels * 0.24f).toInt()
                lp.width = FrameLayout.LayoutParams.MATCH_PARENT
                lp.height = FrameLayout.LayoutParams.MATCH_PARENT
                lp.setMargins(marginH, topM, marginH, botM)
            }
            else -> {
                // FULL_SCREEN (fills entire safe zone between Header & Prayer Schedule Footer)
                val topM = (dm.heightPixels * 0.175f).toInt()
                val botM = (dm.heightPixels * 0.223f).toInt()
                lp.width = FrameLayout.LayoutParams.MATCH_PARENT
                lp.height = FrameLayout.LayoutParams.MATCH_PARENT
                lp.setMargins(0, topM, 0, botM)
            }
        }
        tv.layoutParams = lp

        val zoom = s.cameraZoomPercent.coerceIn(50, 200) / 100f
        tv.scaleX = if (s.cameraMirror) -zoom else zoom
        tv.scaleY = zoom
        tv.translationX = s.cameraOffsetX.coerceIn(-300, 300).toFloat()
        tv.translationY = s.cameraOffsetY.coerceIn(-300, 300).toFloat()
        tv.rotation = (s.cameraRotation % 360).toFloat()

        // GPU Brightness & Contrast Adjustment
        val contrast = s.cameraContrast.coerceIn(50, 200) / 100f
        val brightness = s.cameraBrightness.coerceIn(-50, 50) * 2.55f
        if (s.cameraContrast != 100 || s.cameraBrightness != 0) {
            val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
            val cm = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
            tv.setLayerPaint(paint)
        } else {
            tv.setLayerPaint(null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(cameraId: String, surfaceTexture: SurfaceTexture?) {
        if (surfaceTexture == null) return
        closeCameraOnly()
        startBgThread()
        hideStatus()

        try {
            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    startPreviewSession(camera, surfaceTexture)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    try { camera.close() } catch (_: Exception) {}
                    if (cameraDevice === camera) cameraDevice = null
                    container.post { showStatus("Koneksi kamera terputus.") }
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    try { camera.close() } catch (_: Exception) {}
                    if (cameraDevice === camera) cameraDevice = null
                    container.post { showStatus("Gagal membuka kamera (kode $error). Periksa kabel USB/HDMI.") }
                }
            }, bgHandler)
        } catch (e: Exception) {
            showStatus("Kamera tidak dapat dibuka: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun startPreviewSession(camera: CameraDevice, surfaceTexture: SurfaceTexture) {
        try {
            surfaceTexture.setDefaultBufferSize(1280, 720)
            val surface = Surface(surfaceTexture)
            val reqBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
            }
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cameraDevice == null) return
                    captureSession = session
                    try {
                        session.setRepeatingRequest(reqBuilder.build(), null, bgHandler)
                        container.post { hideStatus() }
                    } catch (_: Exception) {}
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    container.post { showStatus("Konfigurasi tampilan kamera gagal.") }
                }
            }, bgHandler)
        } catch (e: Exception) {
            container.post { showStatus("Preview kamera gagal: ${e.message}") }
        }
    }

    private fun startBgThread() {
        if (bgThread != null) return
        bgThread = HandlerThread("TvCameraPreviewThread").apply { start() }
        bgHandler = Handler(bgThread!!.looper)
    }

    private fun stopBgThread() {
        bgThread?.quitSafely()
        try { bgThread?.join(500) } catch (_: Exception) {}
        bgThread = null
        bgHandler = null
    }

    private fun closeCameraOnly() {
        try { captureSession?.close() } catch (_: Exception) {}
        captureSession = null
        try { cameraDevice?.close() } catch (_: Exception) {}
        cameraDevice = null
    }

    fun stop() {
        isActive = false
        activeCameraId = null
        closeCameraOnly()
        stopBgThread()
        container.visibility = View.GONE
    }

    private fun showStatus(msg: String) {
        statusLabel?.text = msg
        statusLabel?.visibility = View.VISIBLE
    }

    private fun hideStatus() {
        statusLabel?.visibility = View.GONE
    }
}
