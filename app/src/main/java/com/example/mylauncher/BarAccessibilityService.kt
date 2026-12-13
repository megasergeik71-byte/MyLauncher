package com.example.mylauncher

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Build
import android.util.TypedValue
import android.content.pm.ApplicationInfo
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Поверх всех приложений:
 *  1) полоска жестов внизу (свайп вверх = домой),
 *  2) остров вокруг камеры со временем и процентами батареи.
 * Окна следуют за поворотом экрана: остров всегда сидит на камере,
 * а текст и полоска остаются прямыми.
 */
class BarAccessibilityService : AccessibilityService() {

    private var wm: WindowManager? = null
    private var bar: View? = null
    private var island: View? = null
    private var toast: View? = null
    private var lastPkg: String? = null
    private val handler = Handler(Looper.getMainLooper())

    // Сюда можно дописать пакеты игр, которые не определяются сами
    private val extraGames = setOf("com.supercell.brawlstars")

    override fun onServiceConnected() {
        super.onServiceConnected()
        getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .edit().putBoolean("bar_service", true).apply()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        addBar()
        addIsland()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) { lastPkg = pkg; return }
        if (pkg == "com.android.systemui" || pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        if (pkg == lastPkg) return
        lastPkg = pkg
        if (isGame(pkg)) showGameToast(pkg)
    }

    private fun isGame(pkg: String): Boolean {
        if (pkg in extraGames) return true
        return try {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            if (Build.VERSION.SDK_INT >= 26 && ai.category == ApplicationInfo.CATEGORY_GAME) return true
            @Suppress("DEPRECATION")
            (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
        } catch (e: Exception) {
            false
        }
    }

    private fun hideToast() {
        handler.removeCallbacksAndMessages(null)
        try { toast?.let { wm?.removeView(it) } } catch (e: Exception) {}
        toast = null
    }

    /** Плашка «[игра], ускорена» над полоской жестов. */
    private fun showGameToast(pkg: String) {
        val d = resources.displayMetrics.density
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) { pkg }
        val icon = try { packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null }

        hideToast()

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = GradientDrawable().apply {
            setColor(Color.argb(225, 28, 28, 30))
            cornerRadius = 24f * d
            setStroke(maxOf(1, d.toInt()), Color.argb(40, 255, 255, 255))
        }
        row.setPadding((14 * d).toInt(), (8 * d).toInt(), (18 * d).toInt(), (8 * d).toInt())

        if (icon != null) {
            val iv = ImageView(this)
            iv.setImageDrawable(icon)
            row.addView(iv, LinearLayout.LayoutParams((26 * d).toInt(), (26 * d).toInt()).apply {
                rightMargin = (10 * d).toInt()
            })
        }
        val tv = TextView(this)
        tv.text = "$label, ускорена"
        tv.setTextColor(Color.WHITE)
        tv.textSize = 13f
        tv.typeface = android.graphics.Typeface.DEFAULT_BOLD
        row.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.y = (36 * d).toInt()

        row.alpha = 0f
        row.translationY = 20f * d
        wm?.addView(row, lp)
        toast = row
        row.animate().alpha(1f).translationY(0f).setDuration(320).start()

        handler.postDelayed({
            row.animate().alpha(0f).translationY(12f * d).setDuration(300)
                .withEndAction { if (toast === row) hideToast() }.start()
        }, 2600)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        removeAll()
        getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .edit().putBoolean("bar_service", false).apply()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeAll()
        super.onDestroy()
    }

    private fun addBar() {
        if (bar != null) return
        val d = resources.displayMetrics.density
        val view = OverlayBarView(this) { performGlobalAction(GLOBAL_ACTION_HOME) }
        val lp = WindowManager.LayoutParams(
            (170 * d).toInt(),
            (30 * d).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm?.addView(view, lp)
        bar = view
    }

    private fun addIsland() {
        if (island != null) return
        val view = IslandView(this)
        // Окно на весь экран, не принимает касаний: всё проходит в приложение под ним
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm?.addView(view, lp)
        island = view
    }

    private fun removeAll() {
        hideToast()
        try { bar?.let { wm?.removeView(it) } } catch (e: Exception) {}
        try { island?.let { wm?.removeView(it) } } catch (e: Exception) {}
        bar = null
        island = null
    }
}

/** Полоска жестов (прозрачнее, чем раньше). */
private class OverlayBarView(ctx: Context, val onSwipeUp: () -> Unit) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 255, 255, 255) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(30, 0, 0, 0) }
    private val rect = RectF()
    private var downY = 0f

    override fun onDraw(canvas: Canvas) {
        val bw = 134f * d
        val bh = 5f * d
        val left = (width - bw) / 2f
        val top = height - 8f * d - bh
        rect.set(left - d, top - d, left + bw + d, top + bh + d)
        canvas.drawRoundRect(rect, bh, bh, edge)
        rect.set(left, top, left + bw, top + bh)
        canvas.drawRoundRect(rect, bh / 2f, bh / 2f, fill)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.rawY
                alpha = 0.6f
            }
            MotionEvent.ACTION_UP -> {
                alpha = 1f
                if (downY - e.rawY > 40f * d) onSwipeUp()
            }
            MotionEvent.ACTION_CANCEL -> alpha = 1f
        }
        return true
    }
}

/**
 * Остров: чёрная «таблетка» вокруг выреза камеры.
 * Сверху: время слева от камеры, проценты справа.
 * Если камера сбоку (телефон на боку): время над камерой, проценты под ней.
 */
private class IslandView(ctx: Context) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics
        )
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private var cutout: RectF? = null
    private var level = 100
    private var charging = false
    private val timeFmt = SimpleDateFormat("H:mm", Locale.getDefault())

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == Intent.ACTION_BATTERY_CHANGED) {
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                if (l >= 0 && s > 0) level = l * 100 / s
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING ||
                    st == BatteryManager.BATTERY_STATUS_FULL
            }
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        context.registerReceiver(receiver, f)
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        try { context.unregisterReceiver(receiver) } catch (e: Exception) {}
        super.onDetachedFromWindow()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (Build.VERSION.SDK_INT >= 28) {
            val r = insets.displayCutout?.boundingRects?.firstOrNull()
            cutout = if (r != null) RectF(r) else null
        }
        invalidate()
        return super.onApplyWindowInsets(insets)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        requestApplyInsets()
        invalidate()
    }

    private fun baseline(cy: Float) = cy - (tp.descent() + tp.ascent()) / 2f

    override fun onDraw(canvas: Canvas) {
        val prefs = context.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("island", true)) return

        val w = width.toFloat()
        val h = height.toFloat()
        // Если выреза нет (или система его не отдала) - рисуем по центру сверху
        val cam = cutout ?: RectF(w / 2f - 10f * d, 19f * d, w / 2f + 10f * d, 39f * d)

        val time = timeFmt.format(Date())
        val batt = "$level%"
        val tw = maxOf(tp.measureText(time), tp.measureText(batt))
        val battColor = when {
            charging -> Color.parseColor("#34C759")
            level <= 20 -> Color.parseColor("#FF453A")
            else -> Color.WHITE
        }
        val cx = cam.centerX()
        val cy = cam.centerY()
        val sideCamera = cam.left < 40f * d || cam.right > w - 40f * d

        if (!sideCamera) {
            // Камера сверху: [время] (камера) [проценты]
            val seg = tw + 16f * d
            val pw = cam.width() + 2f * seg
            val ph = cam.height() + 12f * d
            rect.set(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f)
            if (rect.top < 0f) { rect.bottom -= rect.top; rect.top = 0f }
            canvas.drawRoundRect(rect, ph / 2f, ph / 2f, bg)
            val by = baseline(rect.centerY())
            tp.color = Color.WHITE
            canvas.drawText(time, cam.left - seg / 2f, by, tp)
            tp.color = battColor
            canvas.drawText(batt, cam.right + seg / 2f, by, tp)
        } else {
            // Камера сбоку: время над камерой, проценты под ней
            val th = tp.descent() - tp.ascent()
            val seg = th + 10f * d
            val pw = maxOf(cam.width() + 12f * d, tw + 14f * d)
            val ph = cam.height() + 2f * seg
            rect.set(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f)
            if (rect.left < 0f) { rect.right -= rect.left; rect.left = 0f }
            if (rect.right > w) { rect.left -= rect.right - w; rect.right = w }
            if (rect.top < 0f) { rect.bottom -= rect.top; rect.top = 0f }
            if (rect.bottom > h) { rect.top -= rect.bottom - h; rect.bottom = h }
            canvas.drawRoundRect(rect, minOf(pw, ph) / 2f, minOf(pw, ph) / 2f, bg)
            val tx = rect.centerX()
            tp.color = Color.WHITE
            canvas.drawText(time, tx, baseline(cam.top - seg / 2f), tp)
            tp.color = battColor
            canvas.drawText(batt, tx, baseline(cam.bottom + seg / 2f), tp)
        }
    }
}
