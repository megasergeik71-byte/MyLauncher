package com.example.mylauncher

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Поверх всех приложений:
 *  1) полоска жестов внизу (свайп вверх = домой, долгое нажатие = проверка плашки игры),
 *  2) серый остров вокруг камеры + время слева и значки справа,
 *  3) плашка «[игра], ускорено» над полоской при входе в игру.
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

    override fun onInterrupt() {}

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
        val view = OverlayBarView(
            this,
            onSwipeUp = { performGlobalAction(GLOBAL_ACTION_HOME) },
            onLongPress = { showGameToast(lastPkg ?: packageName) }
        )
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

    private fun hideToast() {
        handler.removeCallbacksAndMessages(null)
        try { toast?.let { wm?.removeView(it) } } catch (e: Exception) {}
        toast = null
    }

    /** Плашка «[игра], ускорено» над полоской жестов. */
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
            setColor(Color.argb(235, 44, 44, 46))
            cornerRadius = 26f * d
            setStroke(maxOf(1, d.toInt()), Color.argb(50, 255, 255, 255))
        }
        row.setPadding((14 * d).toInt(), (9 * d).toInt(), (20 * d).toInt(), (9 * d).toInt())

        if (icon != null) {
            val iv = ImageView(this)
            iv.setImageDrawable(icon)
            row.addView(iv, LinearLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt()).apply {
                rightMargin = (10 * d).toInt()
            })
        }
        val tv = TextView(this)
        tv.text = "$label, ускорено"
        tv.setTextColor(Color.WHITE)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.maxLines = 1
        tv.includeFontPadding = false
        row.addView(
            tv,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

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
        lp.y = (40 * d).toInt()

        row.alpha = 0f
        row.translationY = 20f * d
        wm?.addView(row, lp)
        toast = row
        row.animate().alpha(1f).translationY(0f).setDuration(320).start()

        handler.postDelayed({
            row.animate().alpha(0f).translationY(12f * d).setDuration(300)
                .withEndAction { if (toast === row) hideToast() }.start()
        }, 2800)
    }

    private fun removeAll() {
        hideToast()
        try { bar?.let { wm?.removeView(it) } } catch (e: Exception) {}
        try { island?.let { wm?.removeView(it) } } catch (e: Exception) {}
        bar = null
        island = null
    }
}

/** Полоска жестов (прозрачная). Свайп вверх = домой, долгое нажатие = проверка плашки. */
private class OverlayBarView(
    ctx: Context,
    val onSwipeUp: () -> Unit,
    val onLongPress: () -> Unit
) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 255, 255, 255) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(30, 0, 0, 0) }
    private val rect = RectF()
    private var downY = 0f
    private var fired = false
    private val longRun = Runnable { fired = true; onLongPress() }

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
                fired = false
                alpha = 0.6f
                postDelayed(longRun, 600)
            }
            MotionEvent.ACTION_MOVE -> {
                if (Math.abs(e.rawY - downY) > 12f * d) removeCallbacks(longRun)
            }
            MotionEvent.ACTION_UP -> {
                alpha = 1f
                removeCallbacks(longRun)
                if (!fired && downY - e.rawY > 40f * d) onSwipeUp()
            }
            MotionEvent.ACTION_CANCEL -> {
                alpha = 1f
                removeCallbacks(longRun)
            }
        }
        return true
    }
}

/**
 * Серый остров вокруг камеры. Слева от него время, справа связь, Wi-Fi и батарея.
 * Серые подложки закрывают системную строку состояния, чтобы не было двойных значков.
 */
private class IslandView(ctx: Context) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val grey = Color.BLACK

    // true = закрыть системную строку состояния чёрной полосой (убирает двойные значки,
    // но сверху будет чёрная полоса). false = как на айфоне, только текст и значки.
    private val coverSystemBar = false
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = grey }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
        typeface = Typeface.DEFAULT_BOLD
    }
    private val btp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9f, resources.displayMetrics)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(150, 255, 255, 255)
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val rect = RectF()
    private val oval = RectF()
    private var cutout: RectF? = null
    private var level = 100
    private var charging = false
    @Volatile private var wifi = false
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

    private val netCb = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {
            wifi = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            postInvalidate()
        }
        override fun onLost(n: Network) {
            wifi = false
            postInvalidate()
        }
    }

    private val prefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        postInvalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(prefListener)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        context.registerReceiver(receiver, f)
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(netCb)
        } catch (e: Exception) {}
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        context.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(prefListener)
        try { context.unregisterReceiver(receiver) } catch (e: Exception) {}
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(netCb)
        } catch (e: Exception) {}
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

    // ширина правой группы значков
    private val sigW get() = 16f * d
    private val wifiW get() = 15f * d
    private val batW get() = 28f * d
    private val gap get() = 6f * d

    private fun rightWidth(): Float =
        sigW + gap + (if (wifi) wifiW + gap else 0f) + batW

    override fun onDraw(canvas: Canvas) {
        val prefs = context.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("island", true)) return

        val w = width.toFloat()
        val h = height.toFloat()
        val cam = cutout ?: RectF(w / 2f - 10f * d, 19f * d, w / 2f + 10f * d, 39f * d)
        val autofit = prefs.getBoolean("autofit", true)
        val side = autofit && (cam.left < 40f * d || cam.right > w - 40f * d)

        // --- остров: по настройкам лаунчера (подгонка под камеру или вручную) ---
        val pill = RectF()
        if (!autofit) {
            val iw = prefs.getInt("iw", 120) * d
            val ih = prefs.getInt("ih", 36) * d
            val itop = prefs.getInt("itop", 11) * d
            pill.set(w / 2f - iw / 2f, itop, w / 2f + iw / 2f, itop + ih)
        } else if (!side) {
            val pw = maxOf(cam.width() + 28f * d, 90f * d)
            pill.set(cam.centerX() - pw / 2f, cam.top - 6f * d, cam.centerX() + pw / 2f, cam.bottom + 6f * d)
        } else {
            pill.set(cam.left - 6f * d, cam.top - 6f * d, cam.right + 6f * d, cam.bottom + 6f * d)
            if (pill.left < 0f) { pill.right -= pill.left; pill.left = 0f }
            if (pill.right > w) { pill.left -= pill.right - w; pill.right = w }
        }
        if (pill.top < 0f) { pill.bottom -= pill.top; pill.top = 0f }
        bg.color = grey
        canvas.drawRoundRect(pill, minOf(pill.width(), pill.height()) / 2f, minOf(pill.width(), pill.height()) / 2f, bg)

        // --- строка состояния: время слева, значки справа ---
        val time = timeFmt.format(Date())
        val timeW = tp.measureText(time)
        val rowTop: Float
        val rowBottom: Float
        var leftStart = 8f * d
        var rightEnd = w - 8f * d
        var leftEnd: Float
        var rightStart: Float

        if (!side) {
            rowTop = pill.top
            rowBottom = pill.bottom
            leftEnd = pill.left - 6f * d
            rightStart = pill.right + 6f * d
        } else {
            rowTop = 4f * d
            rowBottom = 30f * d
            if (pill.top < rowBottom + 6f * d) {
                if (pill.centerX() < w / 2f) leftStart = pill.right + 8f * d
                else rightEnd = pill.left - 8f * d
            }
            leftEnd = leftStart + timeW + 28f * d
            rightStart = rightEnd - (rightWidth() + 28f * d)
        }
        val cy = (rowTop + rowBottom) / 2f
        val rr = (rowBottom - rowTop) / 2f

        if (coverSystemBar) {
            rect.set(0f, 0f, w, rowBottom + 2f * d)
            canvas.drawRect(rect, bg)
            canvas.drawRoundRect(pill, minOf(pill.width(), pill.height()) / 2f, minOf(pill.width(), pill.height()) / 2f, bg)
        }

        if (!prefs.getBoolean("ownstatus", true)) return

        // время слева от острова
        tp.color = Color.WHITE
        canvas.drawText(time, leftStart + 22f * d, baseline(cy), tp)

        // значки справа от острова
        var x = rightEnd - 22f * d - rightWidth()
        drawSignal(canvas, x, cy)
        x += sigW + gap
        if (wifi) {
            drawWifi(canvas, x, cy)
            x += wifiW + gap
        }
        drawBattery(canvas, x, cy)
    }

    private fun drawSignal(canvas: Canvas, x: Float, cy: Float) {
        val hh = 11f * d
        val bw = sigW / 5.5f
        val gp = bw * 0.5f
        val hs = floatArrayOf(0.4f, 0.62f, 0.82f, 1f)
        for (i in 0..3) {
            val l = x + i * (bw + gp)
            rect.set(l, cy + hh / 2f - hh * hs[i], l + bw, cy + hh / 2f)
            canvas.drawRoundRect(rect, bw / 3f, bw / 3f, white)
        }
    }

    private fun drawWifi(canvas: Canvas, x: Float, cy: Float) {
        val hh = 11f * d
        val sw = hh * 0.17f
        arc.strokeWidth = sw
        val cx = x + wifiW / 2f
        val by = cy + hh / 2f - sw
        val r3 = by - sw / 2f
        val radii = floatArrayOf(r3 * 0.4f, r3 * 0.7f, r3)
        for (r in radii) {
            oval.set(cx - r, by - r, cx + r, by + r)
            canvas.drawArc(oval, 225f, 90f, false, arc)
        }
        canvas.drawCircle(cx, by, sw * 0.9f, white)
    }

    private fun drawBattery(canvas: Canvas, x: Float, cy: Float) {
        val hh = 12.5f * d
        val capW = 1.8f * d
        val bodyW = batW - capW - d
        val top = cy - hh / 2f
        val r = 4f * d

        // корпус (бледный) и заполнение по уровню, как в iOS
        val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 255, 255) }
        rect.set(x, top, x + bodyW, top + hh)
        canvas.drawRoundRect(rect, r, r, back)

        val frac = level.coerceIn(0, 100) / 100f
        val fc = when {
            charging -> Color.parseColor("#34C759")
            level <= 20 -> Color.parseColor("#FF453A")
            else -> Color.WHITE
        }
        val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fc }
        val save = canvas.save()
        rect.set(x, top, x + bodyW, top + hh)
        val clip = android.graphics.Path()
        clip.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.drawRect(x, top, x + bodyW * frac, top + hh, fp)
        canvas.restoreToCount(save)

        val cap = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 255, 255, 255) }
        rect.set(x + bodyW + 0.8f * d, cy - 2.2f * d, x + bodyW + 0.8f * d + capW, cy + 2.2f * d)
        canvas.drawRoundRect(rect, d, d, cap)

        btp.color = if (level > 45 || charging) Color.BLACK else Color.WHITE
        val ty = cy - (btp.descent() + btp.ascent()) / 2f
        canvas.drawText(level.toString(), x + bodyW / 2f, ty, btp)
    }
}
