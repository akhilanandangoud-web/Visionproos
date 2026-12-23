package com.visionpro.spatial

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var previewLeft: PreviewView
    private lateinit var previewRight: PreviewView
    private lateinit var spatialStage: FrameLayout
    private lateinit var stereoMirror: StereoMirrorView
    private lateinit var homeDock: LinearLayout
    private lateinit var cursorOverlay: SpatialCursorOverlay
    private lateinit var tvHudStatus: TextView
    private lateinit var tvMiniClock: TextView
    private lateinit var btnVrToggle: TextView
    private lateinit var btnCamFlip: TextView
    private lateinit var btnPinMode: TextView

    private lateinit var gyroTracker: SpatialGyroTracker
    private var handTracker: HandPinchTracker? = null
    private lateinit var voiceController: SpatialVoiceController
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var clockTick: Runnable? = null

    private val windows = mutableListOf<SpatialWindowView>()
    private var curYaw = 0f
    private var curPitch = 0f
    private var vrMode = false
    private var useFrontCam = false
    private var screenLocked = false

    private var wasPinching = false
    private var pinchDownTime = 0L
    private var lastPinchX = 0f
    private var lastPinchY = 0f
    private var activeDragWindow: SpatialWindowView? = null

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildSpatialUi())

        gyroTracker = SpatialGyroTracker(this) { yaw, pitch ->
            curYaw = yaw; curPitch = pitch
            if (!screenLocked) runOnUiThread { updateSpatialPositions() }
        }
        voiceController = SpatialVoiceController(
            context = this,
            onStatus = { st -> runOnUiThread { tvHudStatus.text = st } },
            onCommand = { cmd -> runOnUiThread { handleVoiceCommand(cmd) } }
        )
        handTracker = HandPinchTracker(this) { state ->
            runOnUiThread {
                cursorOverlay.updateHand(state)
                handleHandPinch(state)
            }
        }

        startMiniClock()
        if (hasPermissions()) startCamera() else requestPermissions()
    }

    override fun onResume() { super.onResume(); gyroTracker.start() }
    override fun onPause() { gyroTracker.stop(); super.onPause() }

    override fun onDestroy() {
        clockTick?.let { uiHandler.removeCallbacks(it) }
        gyroTracker.stop(); voiceController.stop(); handTracker?.close()
        cameraExecutor.shutdown(); windows.forEach { it.cleanup() }
        super.onDestroy()
    }

    private fun startMiniClock() {
        val fmt = SimpleDateFormat("hh:mm a  •  EEE, MMM d", Locale.getDefault())
        val r = object : Runnable {
            override fun run() {
                tvMiniClock.text = fmt.format(Date())
                uiHandler.postDelayed(this, 10000L)
            }
        }
        clockTick = r; uiHandler.post(r)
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

        stereoMirror = StereoMirrorView(this, spatialStage).apply { visibility = View.GONE }
        rootContainer.addView(stereoMirror, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END))

        homeDock = buildVisionOsHomeDock()
        rootContainer.addView(homeDock, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ).apply { topMargin = dp(16) })

        tvMiniClock = TextView(this).apply {
            text = "00:00"; setTextColor(Color.WHITE); textSize = 11f; paint.isFakeBoldText = true
            setPadding(dp(11), dp(6), dp(11), dp(6)); background = glassPillBg("#AA141824")
        }
        rootContainer.addView(tvMiniClock, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START
        ).apply { leftMargin = dp(14); topMargin = dp(10) })

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(5)); background = glassPillBg("#C2141824")
        }
        btnVrToggle = hudChip("🥽 AR") { toggleVrMode() }
        btnPinMode = hudChip("📌 3D") { togglePinLock() }
        btnCamFlip = hudChip("🔄 Rear") { flipCamera() }
        topBar.addView(btnVrToggle)
        topBar.addView(btnPinMode)
        topBar.addView(btnCamFlip)
        topBar.addView(hudChip("🎯 Center") { gyroTracker.recenter(); tvHudStatus.text = "Recentered in 3D space" })
        topBar.addView(hudChip("⊞ Apps") { toggleHomeDock() })
        topBar.addView(hudChip("🎙") { voiceController.startOnce() })
        rootContainer.addView(topBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END
        ).apply { rightMargin = dp(14); topMargin = dp(10) })

        tvHudStatus = TextView(this).apply {
            text = "Pinch white pill or title bar to move • Windows stay pinned in 3D space"
            setTextColor(Color.WHITE); textSize = 10.5f; setPadding(dp(12), dp(5), dp(12), dp(5)); background = glassPillBg("#9912141E")
        }
        rootContainer.addView(tvHudStatus, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(8) })

        cursorOverlay = SpatialCursorOverlay(this)
        rootContainer.addView(cursorOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return rootContainer
    }

    private fun glassPillBg(colorHex: String) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE; cornerRadius = dp(20).toFloat()
        setColor(Color.parseColor(colorHex)); setStroke(dp(1), Color.parseColor("#66FFFFFF"))
    }

    private fun hudChip(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label; setTextColor(Color.WHITE); textSize = 11f; setPadding(dp(8), dp(4), dp(8), dp(4))
        background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(14).toFloat(); setColor(Color.parseColor("#2AFFFFFF")) }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) }
        setOnClickListener { onClick() }
    }

    private fun buildVisionOsHomeDock(): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(28).toFloat()
                setColor(Color.parseColor("#99161A26")); setStroke(dp(1), Color.parseColor("#77FFFFFF"))
            }
        }
        container.addView(TextView(this).apply {
            text = "VisionProOS"; setTextColor(Color.WHITE); textSize = 13f; paint.isFakeBoldText = true; setPadding(0, 0, 0, dp(8))
        })
        val grid = GridLayout(this).apply { columnCount = 3; rowCount = 2 }
        val apps = listOf(
            Triple("youtube", "▶", "YouTube"), Triple("markets", "📈", "Markets"), Triple("safari", "🧭", "Safari"),
            Triple("notes", "📝", "Notes"), Triple("clock", "🕒", "Clock"), Triple("calc", "🧮", "Calc")
        )
        val colors = listOf("#DC2626", "#10B981", "#2563EB", "#D97706", "#0F172A", "#4F46E5")
        apps.forEachIndexed { idx, (id, icon, name) ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener { openSpatialWindow(id, name) }
            }
            val circle = TextView(this).apply {
                text = icon; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.parseColor(colors[idx])); setStroke(dp(1), Color.parseColor("#88FFFFFF"))
                }
            }
            tile.addView(circle, LinearLayout.LayoutParams(dp(48), dp(48)))
            tile.addView(TextView(this).apply { text = name; setTextColor(Color.WHITE); textSize = 11f; setPadding(0, dp(4), 0, 0) })
            grid.addView(tile)
        }
        container.addView(grid)
        return container
    }

    private fun toggleHomeDock() {
        homeDock.visibility = if (homeDock.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (homeDock.visibility == View.VISIBLE) homeDock.bringToFront()
    }

    private fun togglePinLock() {
        screenLocked = !screenLocked
        btnPinMode.text = if (screenLocked) "🔒 Fixed" else "📌 3D"
        tvHudStatus.text = if (screenLocked) "Windows locked in place on screen" else "3D Room Anchor ON • Windows pinned to space"
    }

    private fun toggleVrMode() {
        vrMode = !vrMode
        btnVrToggle.text = if (vrMode) "🥽 VR" else "🥽 AR"
        previewRight.visibility = if (vrMode) View.VISIBLE else View.GONE
        cursorOverlay.vrStereoMode = vrMode
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val halfW = (rootContainer.width / 2).coerceAtLeast(1)
        stereoMirror.layoutParams = FrameLayout.LayoutParams(halfW, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END)
        spatialStage.layoutParams = FrameLayout.LayoutParams(
            if (vrMode) halfW else FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START
        )
        stereoMirror.mirroring = vrMode
        tvHudStatus.text = if (vrMode) "VR Headset Stereo Mode ON" else "Handheld AR Passthrough ON"
        updateSpatialPositions()
        startCamera()
    }

    private fun flipCamera() {
        useFrontCam = !useFrontCam
        btnCamFlip.text = if (useFrontCam) "🔄 Front" else "🔄 Rear"
        startCamera()
    }

    private fun openSpatialWindow(appId: String, title: String) {
        homeDock.visibility = View.GONE
        val dm = resources.displayMetrics
        val screenH = rootContainer.height.takeIf { it > 0 } ?: dm.heightPixels
        val screenW = (if (vrMode) rootContainer.width / 2 else rootContainer.width).takeIf { it > 0 } ?: dm.widthPixels

        val maxH = (screenH * 0.62f).toInt()
        val cardH = when (appId) {
            "youtube", "markets", "safari" -> maxH
            "clock" -> (screenH * 0.44f).toInt()
            else -> (screenH * 0.58f).toInt()
        }
        val cardW = when (appId) {
            "youtube", "markets", "safari" -> (cardH * 1.55f).toInt().coerceAtMost((screenW * 0.72f).toInt())
            "clock" -> (cardH * 1.65f).toInt()
            else -> (cardH * 1.15f).toInt().coerceAtMost((screenW * 0.62f).toInt())
        }

        val offsetYaw = when (windows.size % 3) { 0 -> curYaw; 1 -> curYaw + 0.38f; else -> curYaw - 0.38f }
        val win = SpatialWindowView(
            context = this, appId = appId, windowTitle = title,
            cardW = cardW, cardH = cardH,
            anchorYaw = offsetYaw, anchorPitch = curPitch,
            onClose = { w ->
                spatialStage.removeView(w); windows.remove(w)
                if (windows.isEmpty()) homeDock.visibility = View.VISIBLE
            },
            onDragDelta = { w, dx, dy -> applyWindowDrag(w, dx, dy) }
        )
        windows.add(win)
        spatialStage.addView(win, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ).apply { topMargin = dp(10) })
        updateSpatialPositions()
        tvHudStatus.text = "Pinned $title in 3D space • Pinch title bar or white pill to move"
    }

    private fun applyWindowDrag(w: SpatialWindowView, dx: Float, dy: Float) {
        val dm = resources.displayMetrics
        val stageW = if (vrMode) dm.widthPixels * 0.5f else dm.widthPixels.toFloat()
        val pxPerRadX = stageW * 0.88f
        val pxPerRadY = dm.heightPixels * 0.78f
        w.anchorYaw += (dx / pxPerRadX)
        w.anchorPitch -= (dy / pxPerRadY)
        updateSpatialPositions()
    }

    private fun clearAllWindows() {
        windows.forEach { it.cleanup(); spatialStage.removeView(it) }
        windows.clear(); homeDock.visibility = View.VISIBLE
        tvHudStatus.text = "Cleared all spatial windows"
    }

    private fun updateSpatialPositions() {
        val dm = resources.displayMetrics
        val stageW = if (vrMode) dm.widthPixels * 0.5f else dm.widthPixels.toFloat()
        val pxPerRadX = stageW * 0.88f
        val pxPerRadY = dm.heightPixels * 0.78f
        for (w in windows) {
            val relYaw = w.anchorYaw - curYaw
            val relPitch = w.anchorPitch - curPitch
            w.translationX = relYaw * pxPerRadX
            w.translationY = -relPitch * pxPerRadY
            val baseS = if (vrMode) 0.74f else 1f
            w.scaleX = baseS * w.userScale
            w.scaleY = baseS * w.userScale
        }
    }

    private fun handleHandPinch(state: HandPinchState) {
        if (!state.detected) {
            if (wasPinching) {
                activeDragWindow?.setGrabbedHighlight(false)
                activeDragWindow = null
                val now = SystemClock.uptimeMillis()
                val ev = MotionEvent.obtain(pinchDownTime, now, MotionEvent.ACTION_CANCEL, lastPinchX, lastPinchY, 0)
                rootContainer.dispatchTouchEvent(ev); ev.recycle()
            }
            wasPinching = false
            return
        }

        val viewW = if (vrMode) rootContainer.width * 0.5f else rootContainer.width.toFloat()
        val viewH = rootContainer.height.toFloat()
        val mapped = cursorOverlay.mapToView(state.normX, state.normY, state.frameW, state.frameH, viewW, viewH)
        val sx = mapped.x; val sy = mapped.y
        val now = SystemClock.uptimeMillis()

        if (state.isPinching && !wasPinching) {
            pinchDownTime = now
            lastPinchX = sx; lastPinchY = sy

            val grabbed = windows.asReversed().firstOrNull { it.isPointInDragHandle(sx, sy) }
            if (grabbed != null) {
                activeDragWindow = grabbed
                grabbed.bringToFront()
                grabbed.setGrabbedHighlight(true)
                tvHudStatus.text = "Moving ${grabbed.windowTitle}… release pinch to pin"
            } else {
                val ev = MotionEvent.obtain(pinchDownTime, now, MotionEvent.ACTION_DOWN, sx, sy, 0)
                rootContainer.dispatchTouchEvent(ev); ev.recycle()
            }
        } else if (state.isPinching && wasPinching) {
            val dx = sx - lastPinchX; val dy = sy - lastPinchY
            lastPinchX = sx; lastPinchY = sy
            val dragWin = activeDragWindow
            if (dragWin != null) {
                applyWindowDrag(dragWin, dx, dy)
            } else {
                val ev = MotionEvent.obtain(pinchDownTime, now, MotionEvent.ACTION_MOVE, sx, sy, 0)
                rootContainer.dispatchTouchEvent(ev); ev.recycle()
            }
        } else if (!state.isPinching && wasPinching) {
            val dragWin = activeDragWindow
            if (dragWin != null) {
                dragWin.setGrabbedHighlight(false)
                activeDragWindow = null
                tvHudStatus.text = "Pinned ${dragWin.windowTitle} here"
            } else {
                val ev = MotionEvent.obtain(pinchDownTime, now, MotionEvent.ACTION_UP, sx, sy, 0)
                rootContainer.dispatchTouchEvent(ev); ev.recycle()
            }
        }
        wasPinching = state.isPinching
    }

    private fun handleVoiceCommand(raw: String) {
        val c = raw.lowercase().trim()
        when {
            c.contains("youtube") -> openSpatialWindow("youtube", "YouTube")
            c.contains("market") || c.contains("stock") || c.contains("chart") -> openSpatialWindow("markets", "Markets")
            c.contains("safari") || c.contains("browser") || c.contains("google") -> openSpatialWindow("safari", "Safari")
            c.contains("note") -> openSpatialWindow("notes", "Notes")
            c.contains("clock") || c.contains("time") -> openSpatialWindow("clock", "Clock")
            c.contains("calc") -> openSpatialWindow("calc", "Calculator")
            c.contains("vr") && !vrMode -> toggleVrMode()
            c.contains("ar") && vrMode -> toggleVrMode()
            c.contains("lock") && !screenLocked -> togglePinLock()
            c.contains("unlock") && screenLocked -> togglePinLock()
            c.contains("center") || c.contains("reset") -> gyroTracker.recenter()
            c.contains("close") || c.contains("clear") -> clearAllWindows()
            c.contains("home") || c.contains("app") -> toggleHomeDock()
            c.contains("flip") || c.contains("front") || c.contains("rear") -> flipCamera()
        }
    }

    @Suppress("DEPRECATION")
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                provider.unbindAll()
                val selector = if (useFrontCam) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val p1 = Preview.Builder().build().also { it.setSurfaceProvider(previewLeft.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(320, 240))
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
