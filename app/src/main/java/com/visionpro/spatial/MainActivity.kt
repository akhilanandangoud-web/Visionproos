package com.visionpro.spatial

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var previewLeft: PreviewView
    private lateinit var previewRight: PreviewView
    private lateinit var spatialStage: FrameLayout
    private lateinit var homeDock: LinearLayout
    private lateinit var cursorOverlay: SpatialCursorOverlay
    private lateinit var tvHudStatus: TextView
    private lateinit var btnVrToggle: TextView
    private lateinit var btnCamFlip: TextView

    private lateinit var gyroTracker: SpatialGyroTracker
    private var handTracker: HandPinchTracker? = null
    private lateinit var voiceController: SpatialVoiceController
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val windows = mutableListOf<SpatialWindowView>()
    private var curYaw = 0f
    private var curPitch = 0f
    private var vrMode = false
    private var useFrontCam = false
    private var wasPinching = false

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildSpatialUi())

        gyroTracker = SpatialGyroTracker(this) { yaw, pitch ->
            curYaw = yaw; curPitch = pitch
            runOnUiThread { updateSpatialPositions() }
        }
        voiceController = SpatialVoiceController(
            context = this,
            onStatus = { st -> runOnUiThread { tvHudStatus.text = st } },
            onCommand = { cmd -> runOnUiThread { handleVoiceCommand(cmd) } }
        )
        handTracker = HandPinchTracker(this) { state ->
            runOnUiThread { cursorOverlay.updateHand(state); handleHandPinch(state) }
        }

        if (hasPermissions()) startCamera() else requestPermissions()
    }

    override fun onResume() { super.onResume(); gyroTracker.start() }
    override fun onPause() { gyroTracker.stop(); super.onPause() }

    override fun onDestroy() {
        gyroTracker.stop(); voiceController.stop(); handTracker?.close()
        cameraExecutor.shutdown(); windows.forEach { it.cleanup() }
        super.onDestroy()
    }

    private fun hasPermissions(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestPermissions() {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), 2001)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else Toast.makeText(this, "Camera permission is required", Toast.LENGTH_LONG).show()
    }

    private fun buildSpatialUi(): View {
        rootContainer = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        val camRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        previewLeft = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        previewRight = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; visibility = View.GONE }
        camRow.addView(previewLeft, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        camRow.addView(previewRight, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        rootContainer.addView(camRow, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        spatialStage = FrameLayout(this).apply { clipChildren = false }
        rootContainer.addView(spatialStage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        homeDock = buildVisionOsHomeDock()
        rootContainer.addView(homeDock, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8)); background = glassPillBg("#AA141722"); elevation = dp(12).toFloat()
        }
        btnVrToggle = hudChip("🥽 AR") { toggleVrMode() }
        btnCamFlip = hudChip("🔄 Rear") { flipCamera() }
        topBar.addView(btnVrToggle)
        topBar.addView(btnCamFlip)
        topBar.addView(hudChip("🎯 Center") { gyroTracker.recenter(); tvHudStatus.text = "Recentered in 3D space" })
        topBar.addView(hudChip("⊞ Apps") { toggleHomeDock() })
        topBar.addView(hudChip("🎙") { voiceController.startOnce() })

        rootContainer.addView(topBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply { topMargin = dp(36) })

        tvHudStatus = TextView(this).apply {
            text = "visionOS Ready • Pinch fingers in view or tap Apps"
            setTextColor(Color.WHITE); textSize = 12f; setPadding(dp(14), dp(7), dp(14), dp(7)); background = glassPillBg("#9912141E")
        }
        rootContainer.addView(tvHudStatus, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(24) })

        cursorOverlay = SpatialCursorOverlay(this)
        rootContainer.addView(cursorOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return rootContainer
    }

    private fun glassPillBg(colorHex: String) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE; cornerRadius = dp(24).toFloat()
        setColor(Color.parseColor(colorHex)); setStroke(dp(1), Color.parseColor("#55FFFFFF"))
    }

    private fun hudChip(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label; setTextColor(Color.WHITE); textSize = 12f; setPadding(dp(10), dp(6), dp(10), dp(6))
        background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(16).toFloat(); setColor(Color.parseColor("#2AFFFFFF")) }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun buildVisionOsHomeDock(): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(22), dp(20), dp(22), dp(20))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(34).toFloat()
                setColor(Color.parseColor("#78181C28")); setStroke(dp(1), Color.parseColor("#66FFFFFF"))
            }
            elevation = dp(16).toFloat()
        }
        container.addView(TextView(this).apply {
            text = "VisionProOS"; setTextColor(Color.WHITE); textSize = 16f; paint.isFakeBoldText = true; setPadding(0, 0, 0, dp(14))
        })
        val grid = GridLayout(this).apply { columnCount = 3; rowCount = 2 }
        val apps = listOf(
            Triple("youtube", "▶", "YouTube"), Triple("safari", "🧭", "Safari"), Triple("notes", "📝", "Notes"),
            Triple("clock", "🕒", "Clock"), Triple("calc", "🧮", "Calc"), Triple("close_all", "✕", "Clear")
        )
        val colors = listOf("#DC2626", "#2563EB", "#D97706", "#0F172A", "#4F46E5", "#334155")
        apps.forEachIndexed { idx, (id, icon, name) ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener { if (id == "close_all") clearAllWindows() else openSpatialWindow(id, name) }
            }
            val circle = TextView(this).apply {
                text = icon; textSize = 24f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.parseColor(colors[idx])); setStroke(dp(1), Color.parseColor("#88FFFFFF"))
                }
                elevation = dp(8).toFloat()
            }
            tile.addView(circle, LinearLayout.LayoutParams(dp(58), dp(58)))
            tile.addView(TextView(this).apply { text = name; setTextColor(Color.WHITE); textSize = 12f; setPadding(0, dp(6), 0, 0) })
            grid.addView(tile)
        }
        container.addView(grid)
        return container
    }

    private fun toggleHomeDock() { homeDock.visibility = if (homeDock.visibility == View.VISIBLE) View.GONE else View.VISIBLE }

    private fun toggleVrMode() {
        vrMode = !vrMode
        btnVrToggle.text = if (vrMode) "🥽 VR" else "🥽 AR"
        previewRight.visibility = if (vrMode) View.VISIBLE else View.GONE
        cursorOverlay.vrStereoMode = vrMode
        requestedOrientation = if (vrMode) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        tvHudStatus.text = if (vrMode) "VR Headset Stereo Mode ON" else "Handheld AR Passthrough ON"
        startCamera()
    }

    private fun flipCamera() {
        useFrontCam = !useFrontCam
        btnCamFlip.text = if (useFrontCam) "🔄 Front" else "🔄 Rear"
        startCamera()
    }

    private fun openSpatialWindow(appId: String, title: String) {
        homeDock.visibility = View.GONE
        val offsetYaw = when (windows.size % 3) { 0 -> curYaw; 1 -> curYaw + 0.42f; else -> curYaw - 0.42f }
        val win = SpatialWindowView(
            context = this, appId = appId, title = title, anchorYaw = offsetYaw, anchorPitch = curPitch,
            onClose = { w -> spatialStage.removeView(w); windows.remove(w); if (windows.isEmpty()) homeDock.visibility = View.VISIBLE },
            onDragDelta = { w, dx, dy ->
                val dm = resources.displayMetrics
                w.anchorYaw += (dx / (dm.widthPixels * 0.9f))
                w.anchorPitch -= (dy / (dm.heightPixels * 0.9f))
                updateSpatialPositions()
            }
        )
        windows.add(win)
        spatialStage.addView(win, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        updateSpatialPositions()
        tvHudStatus.text = "Opened $title in 3D space"
    }

    private fun clearAllWindows() {
        windows.forEach { it.cleanup(); spatialStage.removeView(it) }
        windows.clear(); homeDock.visibility = View.VISIBLE
        tvHudStatus.text = "Cleared all spatial windows"
    }

    private fun updateSpatialPositions() {
        val dm = resources.displayMetrics
        val pxPerRadX = dm.widthPixels * 1.15f
        val pxPerRadY = dm.heightPixels * 1.05f
        if (homeDock.visibility == View.VISIBLE) {
            homeDock.translationX = (-curYaw * pxPerRadX * 0.55f).coerceIn(-dm.widthPixels * 0.8f, dm.widthPixels * 0.8f)
            homeDock.translationY = (curPitch * pxPerRadY * 0.55f).coerceIn(-dm.heightPixels * 0.6f, dm.heightPixels * 0.6f)
            homeDock.rotationY = (curYaw * 14f).coerceIn(-22f, 22f)
        }
        for (w in windows) {
            val relYaw = w.anchorYaw - curYaw
            val relPitch = w.anchorPitch - curPitch
            w.translationX = relYaw * pxPerRadX; w.translationY = -relPitch * pxPerRadY
            w.rotationY = (-relYaw * 18f).coerceIn(-28f, 28f); w.rotationX = (relPitch * 12f).coerceIn(-20f, 20f)
            w.scaleX = if (vrMode) 0.72f else 1f; w.scaleY = if (vrMode) 0.72f else 1f
        }
    }

    private fun handleHandPinch(state: HandPinchState) {
        if (!state.detected) { wasPinching = false; return }
        val sx = state.normX * rootContainer.width; val sy = state.normY * rootContainer.height
        val now = SystemClock.uptimeMillis()
        if (state.isPinching && !wasPinching) {
            val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, sx, sy, 0)
            rootContainer.dispatchTouchEvent(ev); ev.recycle()
        } else if (state.isPinching && wasPinching) {
            val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, sx, sy, 0)
            rootContainer.dispatchTouchEvent(ev); ev.recycle()
        } else if (!state.isPinching && wasPinching) {
            val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, sx, sy, 0)
            rootContainer.dispatchTouchEvent(ev); ev.recycle()
        }
        wasPinching = state.isPinching
    }

    private fun handleVoiceCommand(raw: String) {
        val c = raw.lowercase().trim()
        when {
            c.contains("youtube") -> openSpatialWindow("youtube", "YouTube")
            c.contains("safari") || c.contains("browser") || c.contains("google") -> openSpatialWindow("safari", "Safari")
            c.contains("note") -> openSpatialWindow("notes", "Notes")
            c.contains("clock") || c.contains("time") -> openSpatialWindow("clock", "Clock")
            c.contains("calc") -> openSpatialWindow("calc", "Calculator")
            c.contains("vr") && !vrMode -> toggleVrMode()
            c.contains("ar") && vrMode -> toggleVrMode()
            c.contains("center") || c.contains("reset") -> gyroTracker.recenter()
            c.contains("close") || c.contains("clear") -> clearAllWindows()
            c.contains("home") || c.contains("app") -> toggleHomeDock()
            c.contains("flip") || c.contains("front") || c.contains("rear") -> flipCamera()
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                provider.unbindAll()
                val selector = if (useFrontCam) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val p1 = Preview.Builder().build().also { it.setSurfaceProvider(previewLeft.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build().also { ia -> ia.setAnalyzer(cameraExecutor) { proxy -> handTracker?.processFrame(proxy, mirrorX = useFrontCam) } }
                if (vrMode) {
                    try {
                        val p2 = Preview.Builder().build().also { it.setSurfaceProvider(previewRight.surfaceProvider) }
                        provider.bindToLifecycle(this, selector, p1, p2, analysis)
                    } catch (_: Throwable) {
                        provider.unbindAll()
                        provider.bindToLifecycle(this, selector, p1, analysis)
                    }
                } else {
                    provider.bindToLifecycle(this, selector, p1, analysis)
                }
            } catch (_: Throwable) {
                runOnUiThread { tvHudStatus.text = "Camera unavailable" }
            }
        }, ContextCompat.getMainExecutor(this))
    }
}
