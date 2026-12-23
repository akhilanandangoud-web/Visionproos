package com.visionpro.spatial

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

class SpatialCursorOverlay(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private var state = HandPinchState(false, 0.5f, 0.5f, 1f, false)
    var vrStereoMode: Boolean = false
        set(value) { field = value; invalidate() }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3f * density; color = Color.WHITE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; color = Color.parseColor("#6638BDF8")
    }
    private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * density; color = Color.parseColor("#CCFFFFFF")
    }

    fun updateHand(s: HandPinchState) { state = s; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (vrStereoMode) {
            val mid = width / 2f
            canvas.drawLine(mid, 0f, mid, height.toFloat(), reticlePaint)
            canvas.drawCircle(width * 0.25f, height * 0.5f, 7f * density, reticlePaint)
            canvas.drawCircle(width * 0.75f, height * 0.5f, 7f * density, reticlePaint)
        }
        if (!state.detected) return
        val cx = state.normX * width; val cy = state.normY * height
        val radius = (10f + 16f * state.pinchRatio) * density
        if (state.isPinching) {
            ringPaint.color = Color.parseColor("#38BDF8"); fillPaint.color = Color.parseColor("#AA38BDF8")
            canvas.drawCircle(cx, cy, 11f * density, fillPaint); canvas.drawCircle(cx, cy, 15f * density, ringPaint)
        } else {
            ringPaint.color = Color.parseColor("#E6FFFFFF"); fillPaint.color = Color.parseColor("#28FFFFFF")
            canvas.drawCircle(cx, cy, radius, fillPaint); canvas.drawCircle(cx, cy, radius, ringPaint)
        }
    }
}
