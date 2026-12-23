package com.visionpro.spatial

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot

data class HandPinchState(
    val detected: Boolean,
    val normX: Float,
    val normY: Float,
    val pinchRatio: Float,
    val isPinching: Boolean,
    val frameW: Int = 1,
    val frameH: Int = 1,
    val landmarks: List<PointF> = emptyList()
)

class HandPinchTracker(
    context: Context,
    private val onState: (HandPinchState) -> Unit
) {
    private var landmarker: HandLandmarker? = null
    @Volatile var enabled: Boolean = true
    private val busy = AtomicBoolean(false)
    private var lastFrameMs = 0L
    private var lastFrameW = 1
    private var lastFrameH = 1
    private var smoothX = 0.5f
    private var smoothY = 0.5f
    private var wasPinching = false
    private var pinchConfirmFrames = 0

    init {
        try {
            val base = BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build()
            val opts = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.50f)
                .setMinTrackingConfidence(0.50f)
                .setMinHandPresenceConfidence(0.50f)
                .setResultListener { result, _ ->
                    busy.set(false)
                    handleResult(result)
                }
                .setErrorListener { busy.set(false) }
                .build()
            landmarker = HandLandmarker.createFromOptions(context, opts)
        } catch (_: Throwable) { landmarker = null }
    }

    fun processFrame(imageProxy: ImageProxy, mirrorX: Boolean) {
        if (!enabled || landmarker == null) { imageProxy.close(); return }
        val now = SystemClock.uptimeMillis()
        if (now - lastFrameMs < 66L || !busy.compareAndSet(false, true)) {
            imageProxy.close(); return
        }
        lastFrameMs = now
        try {
            val bmp = imageProxy.toBitmap()
            val rot = imageProxy.imageInfo.rotationDegrees
            val upright = if (rot != 0 || mirrorX) {
                val mat = Matrix().apply {
                    if (rot != 0) postRotate(rot.toFloat())
                    if (mirrorX) postScale(-1f, 1f, bmp.width / 2f, bmp.height / 2f)
                }
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, mat, false).also {
                    if (it !== bmp) bmp.recycle()
                }
            } else bmp
            lastFrameW = upright.width.coerceAtLeast(1)
            lastFrameH = upright.height.coerceAtLeast(1)
            landmarker?.detectAsync(BitmapImageBuilder(upright).build(), now)
        } catch (_: Throwable) {
            busy.set(false)
        } finally { imageProxy.close() }
    }

    private fun handleResult(res: HandLandmarkerResult) {
        val hands = res.landmarks()
        if (hands.isEmpty() || hands[0].size < 21) {
            wasPinching = false
            pinchConfirmFrames = 0
            onState(HandPinchState(false, smoothX, smoothY, 1f, false, lastFrameW, lastFrameH, emptyList()))
            return
        }
        val lm = hands[0]
        val pts = ArrayList<PointF>(21)
        for (i in 0 until 21) {
            pts.add(PointF(lm[i].x().coerceIn(0f, 1f), lm[i].y().coerceIn(0f, 1f)))
        }
        val thumb = lm[4]; val index = lm[8]
        val rawX = ((thumb.x() + index.x()) * 0.5f).coerceIn(0f, 1f)
        val rawY = ((thumb.y() + index.y()) * 0.5f).coerceIn(0f, 1f)
        smoothX += (rawX - smoothX) * 0.55f
        smoothY += (rawY - smoothY) * 0.55f

        val dist = hypot((thumb.x() - index.x()).toDouble(), (thumb.y() - index.y()).toDouble()).toFloat()
        val rawPinch = if (wasPinching) dist < 0.088f else dist < 0.060f
        if (rawPinch && !wasPinching) {
            pinchConfirmFrames++
            if (pinchConfirmFrames >= 2) wasPinching = true
        } else if (!rawPinch) {
            pinchConfirmFrames = 0
            wasPinching = false
        }

        val ratio = ((dist - 0.03f) / 0.11f).coerceIn(0f, 1f)
        onState(HandPinchState(true, smoothX, smoothY, ratio, wasPinching, lastFrameW, lastFrameH, pts))
    }

    fun close() { try { landmarker?.close() } catch (_: Throwable) {}; landmarker = null }
}
