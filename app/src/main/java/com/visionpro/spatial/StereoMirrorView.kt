package com.visionpro.spatial

import android.content.Context
import android.graphics.Canvas
import android.view.View

class StereoMirrorView(
    context: Context,
    private val sourceView: View
) : View(context) {

    var mirroring: Boolean = false
        set(value) {
            field = value
            visibility = if (value) VISIBLE else GONE
            if (value) invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!mirroring || sourceView.width <= 0 || sourceView.height <= 0) return
        canvas.save()
        sourceView.draw(canvas)
        canvas.restore()
        postInvalidateOnAnimation()
    }
}
