package com.visionpro.spatial

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlin.math.hypot

data class HandPinchState(
    val detected: Boolean,
    val normX: Float,
    val normY: Float,
    val pinchRatio: Float,
    val isPinching: Boolean
)

class HandPinchTracker(
    context: Context,
    private val onState: (HandPinchState) -> Unit
) {
    private var landmarker: HandLandmarker? = null
    @Volatile var enabled: Boolean = true
    private var lastFrameMs = 0L
    private var smoothX = 0.5f
    private var smoothY = 0.5f
    private var wasPinching = false

    init {
        try {
            val base = BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build()
            val opts = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.55f)
                .setMinTrackingConfidence(0.55f)
                .setMinHandPresenceConfidence(0.55f)
                .setResultListener { result, _ -> handleResult(result) }
                .setErrorListener { }
                .build()
            landmarker = HandLandmarker.createFromOptions(context, opts)
        } catch (_: Throwable) { landmarker = null }
    }

    fun processFrame(imageProxy: ImageProxy, mirrorX: Boolean) {
        if (!enabled || landmarker == null) { imageProxy.close(); return }
        val now = SystemClock.uptimeMillis()
        if (now - lastFrameMs < 45L) { imageProxy.close(); return }
        lastFrameMs = now
        try {
            val bmp = imageProxy.toBitmap()
            val rot = imageProxy.imageInfo.rotationDegrees
            val mat = Matrix().apply {
                if (rot != 0) postRotate(rot.toFloat())
                if (mirrorX) postScale(-1f, 1f, bmp.width / 2f, bmp.height / 2f)
            }
            val upright = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, mat, true)
            if (upright !== bmp) bmp.recycle()
            landmarker?.detectAsync(BitmapImageBuilder(upright).build(), now)
        } catch (_: Throwable) {
        } finally { imageProxy.close() }
    }

    private fun handleResult(res: HandLandmarkerResult) {
        val hands = res.landmarks()
        if (hands.isEmpty() || hands[0].size < 9) {
            wasPinching = false
            onState(HandPinchState(false, smoothX, smoothY, 1f, false))
            return
        }
        val lm = hands[0]
        val thumb = lm[4]; val index = lm[8]
        val rawX = ((thumb.x() + index.x()) * 0.5f).coerceIn(0f, 1f)
        val rawY = ((thumb.y() + index.y()) * 0.5f).coerceIn(0f, 1f)
        smoothX += (rawX - smoothX) * 0.42f
        smoothY += (rawY - smoothY) * 0.42f
        val dist = hypot((thumb.x() - index.x()).toDouble(), (thumb.y() - index.y()).toDouble()).toFloat()
        val pinching = if (wasPinching) dist < 0.072f else dist < 0.052f
        wasPinching = pinching
        onState(HandPinchState(true, smoothX, smoothY, ((dist - 0.03f) / 0.10f).coerceIn(0f, 1f), pinching))
    }

    fun close() { try { landmarker?.close() } catch (_: Throwable) {}; landmarker = null }
}
