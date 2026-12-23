package com.visionpro.spatial

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.view.View
import kotlin.math.max

class SpatialCursorOverlay(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private var state = HandPinchState(false, 0.5f, 0.5f, 1f, false)
    var vrStereoMode: Boolean = false
        set(value) { field = value; invalidate() }

    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.2f * density; color = Color.parseColor("#B8FFFFFF")
        strokeCap = Paint.Cap.ROUND
    }
    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; color = Color.parseColor("#E6FFFFFF")
    }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; color = Color.parseColor("#FF38BDF8")
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.8f * density; color = Color.WHITE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; color = Color.parseColor("#4438BDF8")
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3.2f * density; color = Color.parseColor("#FF38BDF8")
        strokeCap = Paint.Cap.ROUND
    }
    private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.8f * density; color = Color.parseColor("#CCFFFFFF")
    }
    private val arcRect = RectF()

    private val connections = arrayOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 4,
        0 to 5, 5 to 6, 6 to 7, 7 to 8,
        5 to 9, 9 to 10, 10 to 11, 11 to 12,
        9 to 13, 13 to 14, 14 to 15, 15 to 16,
        13 to 17, 17 to 18, 18 to 19, 19 to 20, 0 to 17
    )

    fun updateHand(s: HandPinchState) { state = s; invalidate() }

    fun mapToView(nx: Float, ny: Float, frameW: Int, frameH: Int, viewW: Float, viewH: Float): PointF {
        if (frameW <= 0 || frameH <= 0 || viewW <= 0f || viewH <= 0f) return PointF(nx * viewW, ny * viewH)
        val scale = max(viewW / frameW.toFloat(), viewH / frameH.toFloat())
        val scaledW = frameW * scale
        val scaledH = frameH * scale
        val dx = (scaledW - viewW) * 0.5f
        val dy = (scaledH - viewH) * 0.5f
        return PointF((nx * scaledW - dx).coerceIn(0f, viewW), (ny * scaledH - dy).coerceIn(0f, viewH))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (vrStereoMode) {
            val mid = w * 0.5f
            canvas.drawLine(mid, 0f, mid, h, reticlePaint)
            canvas.drawCircle(w * 0.25f, h * 0.5f, 5f * density, reticlePaint)
            canvas.drawCircle(w * 0.75f, h * 0.5f, 5f * density, reticlePaint)
            if (state.detected) {
                drawHand(canvas, w * 0.5f, h, 0f)
                drawHand(canvas, w * 0.5f, h, w * 0.5f)
            }
        } else if (state.detected) {
            drawHand(canvas, w, h, 0f)
        }
    }

    private fun drawHand(canvas: Canvas, viewW: Float, viewH: Float, offsetX: Float) {
        val lms = state.landmarks
        if (lms.size >= 21) {
            val mapped = ArrayList<PointF>(21)
            for (pt in lms) {
                val p = mapToView(pt.x, pt.y, state.frameW, state.frameH, viewW, viewH)
                mapped.add(PointF(p.x + offsetX, p.y))
            }
            for ((a, b) in connections) {
                canvas.drawLine(mapped[a].x, mapped[a].y, mapped[b].x, mapped[b].y, bonePaint)
            }
            for (i in 0 until 21) {
                val r = if (i == 4 || i == 8) 4.8f * density else 2.6f * density
                canvas.drawCircle(mapped[i].x, mapped[i].y, r, if (i == 4 || i == 8) tipPaint else jointPaint)
            }
        }

        val c = mapToView(state.normX, state.normY, state.frameW, state.frameH, viewW, viewH)
        val cx = c.x + offsetX; val cy = c.y
        val baseR = (10f + 13f * state.pinchRatio) * density
        if (state.isPinching) {
            fillPaint.color = Color.parseColor("#8838BDF8")
            ringPaint.color = Color.parseColor("#FF38BDF8")
            canvas.drawCircle(cx, cy, 12f * density, fillPaint)
            canvas.drawCircle(cx, cy, 16f * density, ringPaint)
        } else {
            fillPaint.color = Color.parseColor("#24FFFFFF")
            ringPaint.color = Color.parseColor("#E6FFFFFF")
            canvas.drawCircle(cx, cy, baseR, fillPaint)
            canvas.drawCircle(cx, cy, baseR, ringPaint)
            val sweep = ((1f - state.pinchRatio) * 360f).coerceIn(0f, 360f)
            if (sweep > 20f) {
                arcRect.set(cx - baseR, cy - baseR, cx + baseR, cy + baseR)
                canvas.drawArc(arcRect, -90f, sweep, false, arcPaint)
            }
        }
    }
}
