package app.koma.launcher.data

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telecom.Call
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import app.koma.launcher.ui.savedPalette

/**
 * A small pill that floats over the app in front while a call is on: the name (scrolling when it is long), the time and an end button.
 * Tapping it opens the call screen; it can be dragged out of the way. It needs permission to draw over other apps.
 */
object CallPill {
    private val main = Handler(Looper.getMainLooper())
    private var view: View? = null
    private var tick: Runnable? = null

    fun allowed(ctx: Context): Boolean = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

    /** Shows the pill. Returns false if it could not be shown, so the caller can open the call screen instead. */
    fun show(ctx: Context): Boolean {
        if (view != null) return true
        if (!allowed(ctx)) return false
        val app = ctx.applicationContext
        val wm = app.getSystemService(WindowManager::class.java)
        val d = app.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        // Koma's own colours, as far as they can be read outside the app's windows: the page colour, the ink on it and the first tile colour.
        val pal = try { savedPalette(app) } catch (e: Exception) { null }
        val ground = pal?.ground?.toArgb() ?: 0xFF1B1C20.toInt()
        val ink = pal?.onGround?.toArgb() ?: Color.WHITE
        val accent = pal?.tiles?.firstOrNull()?.toArgb() ?: 0xFFE3B48C.toInt()
        val fill = ColorUtils.blendARGB(ground, ink, 0.10f)

        val dot = View(app).apply {
            background = SquircleDrawable(accent, dp(2).toFloat(), d)
            layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(8) }
        }
        val name = TextView(app).apply {
            setTextColor(ink); textSize = 13f; setSingleLine(true); typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            ellipsize = TextUtils.TruncateAt.MARQUEE; marqueeRepeatLimit = -1; isSelected = true
            layoutParams = LinearLayout.LayoutParams(dp(76), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val time = TextView(app).apply {
            setTextColor(ColorUtils.setAlphaComponent(ink, 150)); textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE
            letterSpacing = 0.06f
            setPadding(dp(4), 0, dp(6), 0)
        }
        val end = FrameLayout(app).apply {
            background = SquircleDrawable(0xFFE5484D.toInt(), dp(12).toFloat(), d)
            addView(ImageView(app).apply {
                setImageResource(android.R.drawable.sym_action_call); rotation = 135f
                setColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN)
            }, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(28))
            setOnClickListener { CallCenter.primary()?.disconnect(); hide() }
        }
        val root = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(3), dp(3), dp(3))
            background = SquircleDrawable(ColorUtils.setAlphaComponent(fill, 0xF5), dp(16).toFloat(), d, stroke = ColorUtils.setAlphaComponent(ink, 30), strokeWidth = d)
            elevation = dp(6).toFloat()
            addView(dot); addView(name); addView(time); addView(end)
        }
        val status = app.resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) app.resources.getDimensionPixelSize(it) else dp(24) }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = status + dp(6) }

        // A short touch opens the call screen; a longer drag moves the pill.
        val slop = ViewConfiguration.get(app).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(e.rawX - downX) > slop || kotlin.math.abs(e.rawY - downY) > slop) moved = true
                    if (moved) { lp.x = startX + (e.rawX - downX).toInt(); lp.y = (startY + (e.rawY - downY).toInt()).coerceAtLeast(0); try { wm.updateViewLayout(root, lp) } catch (ex: Exception) { } }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!moved) CallCenter.showScreen(app); true }
                else -> false
            }
        }

        fun refresh() {
            val call = CallCenter.primary()
            name.text = call?.let { CallCenter.meta[it]?.title }.orEmpty().ifEmpty { "Call" }
            dot.alpha = if (call?.callState == Call.STATE_HOLDING) 0.35f else 1f
            val at = call?.details?.connectTimeMillis ?: 0L
            time.text = if (call != null && at > 0 && call.callState == Call.STATE_ACTIVE) {
                val s = ((System.currentTimeMillis() - at) / 1000).coerceAtLeast(0)
                "%d:%02d".format(s / 60, s % 60)
            } else if (call?.callState == Call.STATE_HOLDING) "Hold" else "…"
        }
        refresh()
        try { wm.addView(root, lp) } catch (e: Exception) { return false }
        view = root
        val r = object : Runnable { override fun run() { if (view == null) return; refresh(); main.postDelayed(this, 1000) } }
        tick = r
        main.postDelayed(r, 1000)
        return true
    }

    fun hide() {
        val v = view ?: return
        view = null
        tick?.let { main.removeCallbacks(it) }
        tick = null
        try { v.context.getSystemService(WindowManager::class.java).removeView(v) } catch (e: Exception) { }
    }
}

/**
 * A box with Koma's own corner, as a view background: the same continuous curve and the same limit (a corner never rounds past 31% of the shorter side,
 * so a pill becomes a soft box, not a capsule) as the corner shape used everywhere else in the app. [radius] is what the corner asks for, in pixels.
 */
private class SquircleDrawable(private val color: Int, private val radius: Float, private val density: Float, private val stroke: Int = 0, private val strokeWidth: Float = 0f) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = this@SquircleDrawable.color }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = this@SquircleDrawable.strokeWidth; color = stroke }
    private val path = Path()

    override fun onBoundsChange(b: android.graphics.Rect) {
        val w = b.width().toFloat(); val h = b.height().toFloat()
        val m = minOf(w, h)
        path.reset()
        if (m <= 0f) return
        // Radii asked for are eased down a little (as in the app's shape), then held to 31% of the shorter side. Tiny shapes keep their rounding.
        val dpAsked = radius / density
        val r = if (m <= 18f * density) radius.coerceAtMost(m / 2f)
        else minOf((if (dpAsked <= 14f) dpAsked * 0.9f else 12.6f + (dpAsked - 14f) * 0.5f) * density, m * 0.31f)
        if (m <= 18f * density) { path.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW); path.offset(b.left.toFloat(), b.top.toFloat()); return }
        fun corner(cx: Float, cy: Float, ax: Float, ay: Float, bx: Float, by: Float, first: Boolean) {
            fun x(u: Float, v: Float) = cx + ax * u * r + bx * v * r
            fun y(u: Float, v: Float) = cy + ay * u * r + by * v * r
            if (first) path.moveTo(x(E, 0f), y(E, 0f)) else path.lineTo(x(E, 0f), y(E, 0f))
            path.cubicTo(x(1.08849296f, 0f), y(1.08849296f, 0f), x(0.86840694f, 0f), y(0.86840694f, 0f), x(0.63149379f, 0.07491139f), y(0.63149379f, 0.07491139f))
            path.cubicTo(x(0.37282383f, 0.16905899f), y(0.37282383f, 0.16905899f), x(0.16905899f, 0.37282383f), y(0.16905899f, 0.37282383f), x(0.07491139f, 0.63149379f), y(0.07491139f, 0.63149379f))
            path.cubicTo(x(0f, 0.86840694f), y(0f, 0.86840694f), x(0f, 1.08849296f), y(0f, 1.08849296f), x(0f, E), y(0f, E))
        }
        corner(0f, 0f, 0f, 1f, 1f, 0f, true)
        corner(w, 0f, -1f, 0f, 0f, 1f, false)
        corner(w, h, 0f, -1f, -1f, 0f, false)
        corner(0f, h, 1f, 0f, 0f, -1f, false)
        path.close()
        path.offset(b.left.toFloat(), b.top.toFloat())
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(path, fill)
        if (strokeWidth > 0f && Color.alpha(stroke) > 0) canvas.drawPath(path, line)
    }

    override fun getOutline(outline: android.graphics.Outline) {
        if (Build.VERSION.SDK_INT >= 30 && !path.isEmpty) outline.setPath(path) else outline.setRoundRect(bounds, radius)
    }

    override fun setAlpha(alpha: Int) { fill.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { fill.colorFilter = cf }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT

    private companion object { const val E = 1.52866483f }
}
