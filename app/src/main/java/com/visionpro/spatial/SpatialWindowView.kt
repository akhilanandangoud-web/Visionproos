package com.visionpro.spatial

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SpatialWindowView(
    context: Context,
    val appId: String,
    title: String,
    var anchorYaw: Float,
    var anchorPitch: Float,
    private val onClose: (SpatialWindowView) -> Unit,
    private val onDragDelta: (SpatialWindowView, Float, Float) -> Unit
) : LinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()
    private val clockHandler = Handler(Looper.getMainLooper())
    private var clockRunnable: Runnable? = null

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false; clipToPadding = false

        val glassCard = LinearLayout(context).apply {
            orientation = VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(26).toFloat()
                setColor(Color.parseColor("#B8161A26")); setStroke(dp(1), Color.parseColor("#75FFFFFF"))
            }
            elevation = dp(18).toFloat(); clipToOutline = true
        }

        glassCard.addView(TextView(context).apply {
            text = title; setTextColor(Color.WHITE); textSize = 14f; paint.isFakeBoldText = true
            gravity = Gravity.CENTER; setPadding(dp(14), dp(10), dp(14), dp(8))
            setBackgroundColor(Color.parseColor("#24FFFFFF"))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        glassCard.addView(buildAppContent(appId), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(glassCard, LayoutParams(dp(310), dp(340)))

        val controls = LinearLayout(context).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(4))
        }
        val closeBtn = TextView(context).apply {
            text = "✕"; setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.parseColor("#80222634"))
                setStroke(dp(1), Color.parseColor("#66FFFFFF"))
            }
            setOnClickListener { cleanup(); onClose(this@SpatialWindowView) }
        }
        controls.addView(closeBtn, LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(14) })

        val dragPill = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(6).toFloat()
                setColor(Color.parseColor("#CCFFFFFF"))
            }
        }
        var lastX = 0f; var lastY = 0f
        dragPill.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = ev.rawX; lastY = ev.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - lastX; val dy = ev.rawY - lastY
                    lastX = ev.rawX; lastY = ev.rawY
                    onDragDelta(this@SpatialWindowView, dx, dy); true
                }
                else -> true
            }
        }
        controls.addView(dragPill, LayoutParams(dp(118), dp(9)))
        addView(controls, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildAppContent(id: String): View = when (id) {
        "youtube" -> WebView(context).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false; settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = WebViewClient(); loadUrl("https://m.youtube.com")
        }
        "safari" -> buildBrowserView()
        "notes" -> EditText(context).apply {
            hint = "Write spatial notes floating in your room…"
            setHintTextColor(Color.parseColor("#94A3B8")); setTextColor(Color.WHITE); textSize = 15f
            gravity = Gravity.TOP or Gravity.START; setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        "clock" -> buildClockView()
        "calc" -> buildCalculatorView()
        else -> TextView(context).apply { text = "visionOS Spatial App"; setTextColor(Color.WHITE); gravity = Gravity.CENTER }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildBrowserView(): View {
        val wrap = LinearLayout(context).apply { orientation = VERTICAL }
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL; setPadding(dp(8), dp(6), dp(8), dp(6)); setBackgroundColor(Color.parseColor("#33000000"))
        }
        val etUrl = EditText(context).apply {
            setText("https://www.google.com"); setTextColor(Color.WHITE); textSize = 13f; isSingleLine = true
            setBackgroundColor(Color.parseColor("#33FFFFFF")); setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        val wv = WebView(context).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            webViewClient = WebViewClient(); loadUrl("https://www.google.com")
        }
        val goBtn = Button(context).apply {
            text = "Go"; isAllCaps = false; setTextColor(Color.WHITE); setBackgroundColor(Color.parseColor("#2563EB"))
            setOnClickListener {
                var u = etUrl.text.toString().trim()
                if (!u.startsWith("http")) u = "https://www.google.com/search?q=$u"
                wv.loadUrl(u)
            }
        }
        bar.addView(etUrl, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        bar.addView(goBtn, LayoutParams(dp(56), dp(36)))
        wrap.addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        wrap.addView(wv, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        return wrap
    }

    private fun buildClockView(): View {
        val box = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(20), dp(20), dp(20), dp(20)) }
        val tvTime = TextView(context).apply { setTextColor(Color.WHITE); textSize = 46f; paint.isFakeBoldText = true; gravity = Gravity.CENTER }
        val tvDate = TextView(context).apply { setTextColor(Color.parseColor("#CBD5E1")); textSize = 16f; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
        box.addView(tvTime); box.addView(tvDate)
        val timeFmt = SimpleDateFormat("hh:mm a", Locale.getDefault())
        val dateFmt = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
        val r = object : Runnable {
            override fun run() {
                val now = Date(); tvTime.text = timeFmt.format(now); tvDate.text = dateFmt.format(now)
                clockHandler.postDelayed(this, 1000L)
            }
        }
        clockRunnable = r; clockHandler.post(r)
        return box
    }

    private fun buildCalculatorView(): View {
        val box = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)) }
        val display = TextView(context).apply { text = "0"; setTextColor(Color.WHITE); textSize = 30f; gravity = Gravity.END; setPadding(dp(10), dp(8), dp(10), dp(12)) }
        box.addView(display, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        var cur = ""; var prev = 0.0; var op = ""
        val keys = listOf("7","8","9","÷","4","5","6","×","1","2","3","-","C","0","=","+")
        val grid = GridLayout(context).apply { columnCount = 4; rowCount = 4 }
        for (k in keys) {
            val b = Button(context).apply {
                text = k; textSize = 17f; setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE; cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor(if (k in listOf("÷","×","-","+","=")) "#3B82F6" else "#33FFFFFF"))
                }
                setOnClickListener {
                    when (k) {
                        "C" -> { cur = ""; prev = 0.0; op = ""; display.text = "0" }
                        "+","-","×","÷" -> { prev = cur.toDoubleOrNull() ?: prev; cur = ""; op = k }
                        "=" -> {
                            val bVal = cur.toDoubleOrNull() ?: 0.0
                            val res = when (op) { "+" -> prev + bVal; "-" -> prev - bVal; "×" -> prev * bVal; "÷" -> if (bVal != 0.0) prev / bVal else 0.0; else -> bVal }
                            cur = if (res % 1.0 == 0.0) res.toLong().toString() else String.format(Locale.US, "%.2f", res)
                            display.text = cur; op = ""
                        }
                        else -> { cur += k; display.text = cur }
                    }
                }
            }
            grid.addView(b, GridLayout.LayoutParams().apply { width = dp(64); height = dp(48); setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        box.addView(grid, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        return box
    }

    fun cleanup() { clockRunnable?.let { clockHandler.removeCallbacks(it) } }
}
