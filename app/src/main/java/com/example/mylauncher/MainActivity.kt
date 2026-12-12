package com.example.mylauncher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class SignalView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val r = RectF()
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val bw = w / 5.5f
        val gap = bw * 0.5f
        val hs = floatArrayOf(0.4f, 0.62f, 0.82f, 1f)
        for (i in 0..3) {
            val left = i * (bw + gap)
            r.set(left, h - h * hs[i], left + bw, h)
            canvas.drawRoundRect(r, bw / 3f, bw / 3f, p)
        }
    }
}

class WifiView(ctx: Context) : View(ctx) {
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val oval = RectF()
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val sw = h * 0.17f
        arc.strokeWidth = sw
        val cx = w / 2f
        val cy = h - sw
        val r3 = cy - sw / 2f
        val radii = floatArrayOf(r3 * 0.4f, r3 * 0.7f, r3)
        for (r in radii) {
            oval.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(oval, 225f, 90f, false, arc)
        }
        canvas.drawCircle(cx, cy, sw * 0.9f, dot)
    }
}

class BatteryView(ctx: Context) : View(ctx) {
    var level: Int = 100
        set(v) { field = v; invalidate() }
    var charging: Boolean = false
        set(v) { field = v; invalidate() }

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(120, 255, 255, 255)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val capW = 2f * d
        val bodyW = w - capW - 1f * d

        outlinePaint.strokeWidth = 1f * d
        val half = outlinePaint.strokeWidth / 2f
        rect.set(half, half, bodyW - half, h - half)
        canvas.drawRoundRect(rect, 4f * d, 4f * d, outlinePaint)

        fillPaint.color = Color.argb(120, 255, 255, 255)
        rect.set(bodyW + 0.5f * d, h / 2f - 2f * d, bodyW + 0.5f * d + capW, h / 2f + 2f * d)
        canvas.drawRoundRect(rect, 1f * d, 1f * d, fillPaint)

        val inset = 2f * d
        val frac = level.coerceIn(0, 100) / 100f
        val fw = maxOf(frac * (bodyW - 2f * inset), 2f * d)
        fillPaint.color = when {
            charging -> Color.parseColor("#34C759")
            level <= 20 -> Color.parseColor("#FF453A")
            else -> Color.WHITE
        }
        rect.set(inset, inset, inset + fw, h - inset)
        canvas.drawRoundRect(rect, 2.5f * d, 2.5f * d, fillPaint)

        textPaint.textSize = 8.5f * d
        textPaint.color = if (level > 45 || charging) Color.BLACK else Color.WHITE
        val ty = h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(level.toString(), bodyW / 2f, ty, textPaint)
    }
}

class MainActivity : Activity() {

    data class AppItem(val label: String, val pkg: String, val icon: Drawable, val category: String)

    private val prefs by lazy { getSharedPreferences("cfg", MODE_PRIVATE) }
    private var allApps = listOf<AppItem>()
    private var pageViews = listOf<View>()
    private lateinit var root: FrameLayout
    private lateinit var pager: ViewPager
    private lateinit var bottomBar: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var islandView: View
    private lateinit var timeView: TextClock
    private lateinit var rightBox: LinearLayout
    private lateinit var signalV: SignalView
    private lateinit var wifiV: WifiView
    private lateinit var batteryV: BatteryView
    private var cutoutRect: Rect? = null
    private var libSearch: EditText? = null
    private var overlay: View? = null
    private var editor: View? = null
    private val pagerAdapter = PagesAdapter()

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            applyBattery(i)
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val wifi = networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            runOnUiThread { applyNet(wifi) }
        }
        override fun onLost(network: Network) {
            runOnUiThread { applyNet(false) }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun pi(k: String, d: Int) = prefs.getInt(k, d)
    private fun pb(k: String, d: Boolean) = prefs.getBoolean(k, d)
    private fun save(k: String, v: Int) { prefs.edit().putInt(k, v).apply() }
    private fun save(k: String, v: Boolean) { prefs.edit().putBoolean(k, v).apply() }

    private val cols: Int get() = pi("cols", 4)
    private val iconSize: Int get() = pi("size", 60)
    private val roundPct: Int get() = pi("round", 28)
    private val glassAlpha: Int get() = pi("glass", 70)
    private val showLabels: Boolean get() = pb("labels", true)
    private val glassIcons: Boolean get() = pi("style", 0) == 1
    private val animMode: Int get() = pi("anim", 1)
    private val animMs: Int get() = pi("animms", 280)
    private val swipeBlur: Boolean get() = pb("swipeblur", true)
    private val blurMax: Int get() = pi("blurmax", 22)

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun glass(radiusPx: Float, topAlpha: Int, bottomAlpha: Int, strokeAlpha: Int = 110): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(topAlpha, 255, 255, 255),
                Color.argb(bottomAlpha, 255, 255, 255)
            )
        ).apply {
            cornerRadius = radiusPx
            setStroke(dp(1), Color.argb(strokeAlpha, 255, 255, 255))
        }

    private fun darkGlass(r: Float, topOnly: Boolean): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(225, 44, 44, 58), Color.argb(240, 24, 24, 34))
        ).apply {
            if (topOnly) cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) else cornerRadius = r
            setStroke(dp(1), Color.argb(70, 255, 255, 255))
        }

    private fun txt(s: String, size: Float, bold: Boolean = false, color: Int = Color.WHITE): TextView =
        TextView(this).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun setBlur(v: View, radius: Float) {
        if (Build.VERSION.SDK_INT < 31) return
        val q = Math.round(radius * 2f) / 2f
        if (v.tag == q) return
        v.tag = q
        if (q < 0.5f) v.setRenderEffect(null)
        else v.setRenderEffect(RenderEffect.createBlurEffect(q, q, Shader.TileMode.CLAMP))
    }

    private fun fresh(d: Drawable): Drawable = d.constantState?.newDrawable(resources)?.mutate() ?: d

    private fun styleIcon(iv: ImageView) {
        if (glassIcons) {
            val m = ColorMatrix().apply { setSaturation(0.08f) }
            val lift = ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, 45f,
                    0f, 1f, 0f, 0f, 45f,
                    0f, 0f, 1f, 0f, 45f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            m.postConcat(lift)
            iv.setColorFilter(ColorMatrixColorFilter(m))
            iv.alpha = 0.92f
        } else {
            iv.clearColorFilter()
        }
    }

    private fun tile(icon: Drawable, sizePx: Int): FrameLayout {
        val r = sizePx * roundPct / 100f
        val pad = (sizePx * 0.13f).toInt()
        val frame = FrameLayout(this)
        frame.background = glass(r, glassAlpha + 40, glassAlpha)
        val iv = ImageView(this)
        iv.setImageDrawable(fresh(icon))
        iv.setPadding(pad, pad, pad, pad)
        styleIcon(iv)
        frame.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
        return frame
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        root = FrameLayout(this)
        pager = ViewPager(this)
        pager.adapter = pagerAdapter
        pager.offscreenPageLimit = 1
        pager.setPageTransformer(false, ViewPager.PageTransformer { page, position ->
            val a = Math.min(Math.abs(position), 1f)
            page.alpha = 1f - 0.65f * a
            val s = 1f - 0.1f * a
            page.scaleX = s
            page.scaleY = s
            setBlur(page, if (swipeBlur) blurMax * a else 0f)
        })
        pager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
                if (editor != null) return
                val last = pageViews.size - 1
                bottomBar.alpha = when {
                    position >= last -> 0f
                    position == last - 1 -> 1f - positionOffset
                    else -> 1f
                }
            }
            override fun onPageSelected(position: Int) {
                if (position != pageViews.size - 1) hideKeyboard()
            }
            override fun onPageScrollStateChanged(state: Int) {}
        })
        root.addView(pager, FrameLayout.LayoutParams(MATCH, MATCH))

        buildTopBar()

        bottomBar = LinearLayout(this)
        bottomBar.orientation = LinearLayout.VERTICAL
        bottomBar.gravity = Gravity.CENTER_HORIZONTAL
        bottomBar.setPadding(dp(16), 0, dp(16), dp(20))

        val pill = txt("Поиск", 12f)
        pill.background = glass(dp(14).toFloat(), 80, 40)
        pill.setPadding(dp(20), dp(6), dp(20), dp(6))
        pill.setOnClickListener { focusLibrarySearch() }
        bottomBar.addView(pill, lp(WRAP, WRAP).apply { bottomMargin = dp(10) })

        dock = LinearLayout(this)
        dock.orientation = LinearLayout.HORIZONTAL
        dock.gravity = Gravity.CENTER
        dock.background = glass(dp(32).toFloat(), 90, 45)
        dock.setPadding(dp(8), dp(10), dp(8), dp(10))
        bottomBar.addView(dock, lp(MATCH, WRAP))

        root.addView(bottomBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 28) {
                cutoutRect = insets.displayCutout?.boundingRects?.firstOrNull { it.top <= dp(8) }
                root.post { layoutTop() }
            }
            insets
        }

        setContentView(root)
        applySystemBars()
        layoutTop()
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars() {
        if (Build.VERSION.SDK_INT >= 28) {
            val a = window.attributes
            a.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = a
        }
        val base = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        window.decorView.systemUiVisibility = if (pb("ownstatus", true)) {
            base or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        } else {
            base
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    private fun buildTopBar() {
        topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(dp(30), 0, dp(30), 0)

        val left = FrameLayout(this)
        timeView = TextClock(this)
        timeView.format24Hour = "H:mm"
        timeView.format12Hour = "H:mm"
        timeView.textSize = 16f
        timeView.typeface = Typeface.DEFAULT_BOLD
        timeView.setTextColor(Color.WHITE)
        left.addView(timeView, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START))

        islandView = View(this)

        rightBox = LinearLayout(this)
        rightBox.orientation = LinearLayout.HORIZONTAL
        rightBox.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        signalV = SignalView(this)
        wifiV = WifiView(this)
        batteryV = BatteryView(this)
        wifiV.visibility = View.GONE
        rightBox.addView(signalV, lp(dp(19), dp(12)).apply { rightMargin = dp(6) })
        rightBox.addView(wifiV, lp(dp(17), dp(12)).apply { rightMargin = dp(6) })
        rightBox.addView(batteryV, lp(dp(28), dp(13)))

        topBar.addView(left, lp(0, MATCH, 1f))
        topBar.addView(islandView, lp(dp(120), dp(36)))
        topBar.addView(rightBox, lp(0, MATCH, 1f))
        root.addView(topBar, FrameLayout.LayoutParams(MATCH, dp(36), Gravity.TOP).apply { topMargin = dp(11) })
    }

    private fun layoutTop() {
        val showIsland = pb("island", true)
        val own = pb("ownstatus", true)
        if (!showIsland && !own) {
            topBar.visibility = View.GONE
            return
        }
        topBar.visibility = View.VISIBLE
        var w = dp(pi("iw", 120))
        var h = dp(pi("ih", 36))
        var top = dp(pi("itop", 11))
        val screenW = resources.displayMetrics.widthPixels
        val cr = cutoutRect
        if (pb("autofit", true) && cr != null && Math.abs(cr.centerX() - screenW / 2) < dp(40)) {
            w = maxOf(cr.width() + dp(28), dp(90))
            h = cr.height() + dp(12)
            top = maxOf(cr.top - dp(6), 0)
        }
        val bg = GradientDrawable()
        bg.setColor(Color.BLACK)
        bg.cornerRadius = h / 2f
        islandView.background = bg
        islandView.layoutParams = lp(w, h)
        islandView.visibility = if (showIsland) View.VISIBLE else View.INVISIBLE
        timeView.visibility = if (own) View.VISIBLE else View.INVISIBLE
        rightBox.visibility = if (own) View.VISIBLE else View.INVISIBLE
        val params = FrameLayout.LayoutParams(MATCH, h, Gravity.TOP)
        params.topMargin = top
        topBar.layoutParams = params
    }

    private fun applyBattery(i: Intent?) {
        if (i == null) return
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        batteryV.level = if (level >= 0 && scale > 0) level * 100 / scale else 100
        batteryV.charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun applyNet(wifi: Boolean) {
        wifiV.visibility = if (wifi) View.VISIBLE else View.GONE
    }

    override fun onResume() {
        super.onResume()
        applySystemBars()
        layoutTop()
        applyBattery(registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(netCallback)
        } catch (e: Exception) {
            applyNet(false)
        }

        closeOverlay()
        pager.animate().cancel()
        bottomBar.animate().cancel()
        if (editor == null) {
            pager.alpha = 1f
            pager.scaleX = 1f
            pager.scaleY = 1f
            pager.translationY = 0f
            setBlur(pager, 0f)
        }
        val keep = pager.currentItem
        loadApps()
        buildPages()
        pagerAdapter.notifyDataSetChanged()
        pager.setCurrentItem(minOf(keep, pageViews.size - 1), false)
        loadDock()
        if (editor == null) {
            bottomBar.alpha = if (pager.currentItem >= pageViews.size - 1) 0f else 1f
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(batteryReceiver)
        } catch (e: Exception) {
        }
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(netCallback)
        } catch (e: Exception) {
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        closeOverlay()
        closeEditor()
        hideKeyboard()
        pager.setCurrentItem(0, true)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            overlay != null -> closeOverlay()
            editor != null -> closeEditor()
            pager.currentItem != 0 -> pager.setCurrentItem(0, true)
        }
    }

    inner class PagesAdapter : PagerAdapter() {
        override fun getCount(): Int = pageViews.size
        override fun isViewFromObject(view: View, obj: Any): Boolean = view === obj
        override fun instantiateItem(container: ViewGroup, position: Int): Any {
            val v = pageViews[position]
            (v.parent as? ViewGroup)?.removeView(v)
            container.addView(v)
            return v
        }
        override fun destroyItem(container: ViewGroup, position: Int, obj: Any) {
            container.removeView(obj as View)
        }
        override fun getItemPosition(obj: Any): Int = PagerAdapter.POSITION_NONE
    }

    private fun categoryOf(info: android.content.pm.ApplicationInfo): String {
        if (Build.VERSION.SDK_INT < 26) return "Утилиты"
        return when (info.category) {
            android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> "Общение"
            android.content.pm.ApplicationInfo.CATEGORY_AUDIO,
            android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> "Развлечения"
            android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> "Креативность"
            android.content.pm.ApplicationInfo.CATEGORY_GAME -> "Игры"
            android.content.pm.Appl
