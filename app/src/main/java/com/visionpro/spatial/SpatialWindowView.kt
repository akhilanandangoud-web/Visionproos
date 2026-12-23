package com.visionpro.spatial

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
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
    val windowTitle: String,
    cardW: Int,
    cardH: Int,
    var anchorYaw: Float,
    var anchorPitch: Float,
    private val onClose: (SpatialWindowView) -> Unit,
    private val onDragDelta: (SpatialWindowView, Float, Float) -> Unit
) : LinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()
    private val clockHandler = Handler(Looper.getMainLooper())
    private var clockRunnable: Runnable? = null
    var userScale: Float = 1f
        private set

    private lateinit var titleBarView: LinearLayout
    private lateinit var dragPillView: View
    private lateinit var btnZoomOut: View
    private lateinit var btnZoomIn: View
    private lateinit var btnClose: View
    private lateinit var dragPillBg: GradientDrawable
    private lateinit var cardBg: GradientDrawable

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        clipToPadding = false

        cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(Color.parseColor("#CC121622"))
            setStroke(dp(1), Color.parseColor("#88FFFFFF"))
        }

        val glassCard = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg
            clipToOutline = true
        }

        titleBarView = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(8), dp(4))
            setBackgroundColor(Color.parseColor("#2EFFFFFF"))
        }

        val tvTitle = TextView(context).apply {
            text = windowTitle
            setTextColor(Color.WHITE)
            textSize = 12.5f
            paint.isFakeBoldText = true
            setPadding(dp(4), 0, dp(8), 0)
        }
        titleBarView.addView(tvTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        fun miniBtn(label: String, bgHex: String, onClick: () -> Unit) = TextView(context).apply {
            text = label; setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.parseColor(bgHex))
                setStroke(dp(1), Color.parseColor("#66FFFFFF"))
            }
            setOnClickListener { onClick() }
        }

        btnZoomOut = miniBtn("−", "#66334155") { userScale = (userScale - 0.12f).coerceAtLeast(0.65f); onDragDelta(this@SpatialWindowView, 0f, 0f) }
        btnZoomIn = miniBtn("+", "#66334155") { userScale = (userScale + 0.12f).coerceAtMost(1.38f); onDragDelta(this@SpatialWindowView, 0f, 0f) }
        btnClose = miniBtn("✕", "#CCEF4444") { cleanup(); onClose(this@SpatialWindowView) }

        val bSz = dp(26)
        titleBarView.addView(btnZoomOut, LayoutParams(bSz, bSz).apply { marginEnd = dp(6) })
        titleBarView.addView(btnZoomIn, LayoutParams(bSz, bSz).apply { marginEnd = dp(7) })
        titleBarView.addView(btnClose, LayoutParams(bSz, bSz))

        attachTouchDrag(titleBarView)
        glassCard.addView(titleBarView, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))
        glassCard.addView(buildAppContent(appId), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(glassCard, LayoutParams(cardW, cardH))

        dragPillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(6).toFloat()
            setColor(Color.parseColor("#E6FFFFFF"))
        }
        dragPillView = View(context).apply { background = dragPillBg }
        attachTouchDrag(dragPillView)
        addView(dragPillView, LayoutParams(dp(116), dp(8)).apply { topMargin = dp(8) })
    }

    fun setGrabbedHighlight(grabbed: Boolean) {
        dragPillBg.setColor(Color.parseColor(if (grabbed) "#FF38BDF8" else "#E6FFFFFF"))
        cardBg.setStroke(dp(if (grabbed) 2 else 1), Color.parseColor(if (grabbed) "#FF38BDF8" else "#88FFFFFF"))
    }

    fun isPointInDragHandle(sx: Float, sy: Float): Boolean {
        val r = Rect()
        for (b in listOf(btnZoomOut, btnZoomIn, btnClose)) {
            if (b.getGlobalVisibleRect(r)) {
                r.inset(-dp(4), -dp(4))
                if (r.contains(sx.toInt(), sy.toInt())) return false
            }
        }
        if (titleBarView.getGlobalVisibleRect(r)) {
            r.inset(-dp(6), -dp(8))
            if (r.contains(sx.toInt(), sy.toInt())) return true
        }
        if (dragPillView.getGlobalVisibleRect(r)) {
            r.inset(-dp(28), -dp(24))
            if (r.contains(sx.toInt(), sy.toInt())) return true
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouchDrag(target: View) {
        var lastX = 0f; var lastY = 0f
        target.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = ev.rawX; lastY = ev.rawY; setGrabbedHighlight(true); true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - lastX; val dy = ev.rawY - lastY
                    lastX = ev.rawX; lastY = ev.rawY
                    onDragDelta(this@SpatialWindowView, dx, dy)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { setGrabbedHighlight(false); true }
                else -> false
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildAppContent(id: String): View = when (id) {
        "youtube" -> WebView(context).apply {
            setBackgroundColor(Color.parseColor("#0B0F19"))
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false; settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = WebViewClient(); loadUrl("https://m.youtube.com")
        }
        "markets" -> WebView(context).apply {
            setBackgroundColor(Color.parseColor("#0B0F19"))
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl("https://www.tradingview.com/chart/?symbol=NASDAQ:AAPL")
        }
        "safari" -> buildBrowserView()
        "notes" -> EditText(context).apply {
            hint = "Write spatial notes floating in your room…"
            setHintTextColor(Color.parseColor("#94A3B8")); setTextColor(Color.WHITE); textSize = 14f
            gravity = Gravity.TOP or Gravity.START; setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        "clock" -> buildClockView()
        "calc" -> buildCalculatorView()
        else -> TextView(context).apply { text = "VisionProOS App"; setTextColor(Color.WHITE); gravity = Gravity.CENTER }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildBrowserView(): View {
        val wrap = LinearLayout(context).apply { orientation = VERTICAL }
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL; setPadding(dp(6), dp(5), dp(6), dp(5)); setBackgroundColor(Color.parseColor("#33000000"))
        }
        val etUrl = EditText(context).apply {
            setText("https://www.google.com"); setTextColor(Color.WHITE); textSize = 12f; isSingleLine = true
            setBackgroundColor(Color.parseColor("#33FFFFFF")); setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val wv = WebView(context).apply {
            setBackgroundColor(Color.parseColor("#0B0F19"))
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            webViewClient = WebViewClient(); loadUrl("https://www.google.com")
        }
        val goBtn = Button(context).apply {
            text = "Go"; isAllCaps = false; textSize = 11f; setTextColor(Color.WHITE); setBackgroundColor(Color.parseColor("#2563EB"))
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener {
                var u = etUrl.text.toString().trim()
                if (!u.startsWith("http")) u = "https://www.google.com/search?q=$u"
                wv.loadUrl(u)
            }
        }
        bar.addView(etUrl, LayoutParams(0, dp(32), 1f).apply { marginEnd = dp(5) })
        bar.addView(goBtn, LayoutParams(dp(48), dp(32)))
        wrap.addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        wrap.addView(wv, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        return wrap
    }

    private fun buildClockView(): View {
        val box = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10)) }
        val tvTime = TextView(context).apply { setTextColor(Color.WHITE); textSize = 38f; paint.isFakeBoldText = true; gravity = Gravity.CENTER }
        val tvDate = TextView(context).apply { setTextColor(Color.parseColor("#CBD5E1")); textSize = 13f; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) }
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
        val box = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(8), dp(4), dp(8), dp(6)) }
        val display = TextView(context).apply { text = "0"; setTextColor(Color.WHITE); textSize = 22f; gravity = Gravity.END; setPadding(dp(8), dp(2), dp(8), dp(4)) }
        box.addView(display, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        var cur = ""; var prev = 0.0; var op = ""
        val keys = listOf("7","8","9","÷","4","5","6","×","1","2","3","-","C","0","=","+")
        val grid = GridLayout(context).apply { columnCount = 4; rowCount = 4 }
        for (k in keys) {
            val b = Button(context).apply {
                text = k; textSize = 13f; setTextColor(Color.WHITE); setPadding(0, 0, 0, 0)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE; cornerRadius = dp(9).toFloat()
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
            grid.addView(b, GridLayout.LayoutParams().apply { width = dp(52); height = dp(34); setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
        box.addView(grid, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        return box
    }

    fun cleanup() { clockRunnable?.let { clockHandler.removeCallbacks(it) } }
}
