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
    private var indicatorView: View? = null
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

        val indicator = HomeIndicatorView(this)
        indicatorView = indicator
        indicator.onSwipeUp = {
            closeOverlay(); closeEditor(); pager.setCurrentItem(0, true)
        }
        root.addView(
            indicator,
            FrameLayout.LayoutParams(dp(134), dp(5), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                .apply { bottomMargin = dp(8) }
        )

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
        val base = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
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
        if (pb("bar_service", false)) {
            topBar.visibility = View.GONE
            return
        }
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
        indicatorView?.visibility = if (pb("bar_service", false)) View.GONE else View.VISIBLE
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
            android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Продуктивность"
            android.content.pm.ApplicationInfo.CATEGORY_MAPS -> "Путешествия"
            android.content.pm.ApplicationInfo.CATEGORY_NEWS -> "Информация и чтение"
            else -> "Утилиты"
        }
    }

    private fun loadApps() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        allApps = packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .map {
                AppItem(
                    it.loadLabel(packageManager).toString(),
                    it.activityInfo.packageName,
                    it.loadIcon(packageManager),
                    categoryOf(it.activityInfo.applicationInfo)
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    private fun buildPages() {
        val c = cols
        val cap0 = c * 4
        val capN = c * 6
        val pages = mutableListOf<View>()
        pages.add(homePage(allApps.take(cap0), true, 4))
        var rest = allApps.drop(cap0)
        while (rest.isNotEmpty()) {
            pages.add(homePage(rest.take(capN), false, 6))
            rest = rest.drop(capN)
        }
        pages.add(libraryPage())
        pageViews = pages
    }

    private fun header(): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, 0, 0, dp(14))
        val clock = TextClock(this)
        clock.format24Hour = "HH:mm"
        clock.format12Hour = "HH:mm"
        clock.textSize = 72f
        clock.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        clock.setTextColor(Color.WHITE)
        clock.setShadowLayer(10f, 0f, 2f, Color.argb(90, 0, 0, 0))
        clock.gravity = Gravity.CENTER
        val date = TextClock(this)
        date.format24Hour = "EEEE, d MMMM"
        date.format12Hour = "EEEE, d MMMM"
        date.textSize = 16f
        date.setTextColor(Color.WHITE)
        date.setShadowLayer(6f, 0f, 2f, Color.argb(90, 0, 0, 0))
        date.gravity = Gravity.CENTER
        box.addView(clock, lp(MATCH, WRAP))
        box.addView(date, lp(MATCH, WRAP))
        return box
    }

    private fun homePage(items: List<AppItem>, withHeader: Boolean, rows: Int): View {
        val page = FrameLayout(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(62), dp(16), dp(150))
        if (withHeader) col.addView(header(), lp(MATCH, WRAP))
        col.addView(gridOf(items, rows), lp(MATCH, 0, 1f))
        page.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        page.setOnLongClickListener { openEditor(); true }
        return page
    }

    private fun gridOf(list: List<AppItem>, rows: Int): LinearLayout {
        val c = cols
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val rowCount = if (rows > 0) rows else (list.size + c - 1) / c
        for (r in 0 until rowCount) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for (k in 0 until c) {
                val idx = r * c + k
                val v: View = if (idx < list.size) appCell(list[idx]) else View(this)
                row.addView(v, lp(0, WRAP, 1f))
            }
            col.addView(row, if (rows > 0) lp(MATCH, 0, 1f) else lp(MATCH, WRAP))
        }
        return col
    }

    private fun appCell(app: AppItem): View {
        val size = dp(iconSize)
        val cell = LinearLayout(this)
        cell.orientation = LinearLayout.VERTICAL
        cell.gravity = Gravity.CENTER_HORIZONTAL
        cell.setPadding(dp(2), dp(6), dp(2), dp(6))
        val t = tile(app.icon, size)
        t.setOnClickListener { launchApp(app.pkg, t) }
        t.setOnLongClickListener { showAppMenu(app); true }
        cell.addView(t, lp(size, size))
        if (showLabels) {
            val l = txt(app.label, 11f)
            l.maxLines = 1
            l.ellipsize = android.text.TextUtils.TruncateAt.END
            l.gravity = Gravity.CENTER
            l.setShadowLayer(4f, 0f, 1f, Color.argb(120, 0, 0, 0))
            cell.addView(l, lp(MATCH, WRAP).apply { topMargin = dp(5) })
        }
        return cell
    }

    private fun libraryPage(): View {
        val sv = ScrollView(this)
        sv.isVerticalScrollBarEnabled = false
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(62), dp(16), dp(32))

        val search = EditText(this)
        search.hint = "Библиотека приложений"
        search.textSize = 15f
        search.setHintTextColor(Color.argb(210, 255, 255, 255))
        search.setTextColor(Color.WHITE)
        search.setSingleLine()
        search.gravity = Gravity.CENTER_VERTICAL
        search.background = glass(dp(22).toFloat(), 80, 40)
        search.setPadding(dp(20), 0, dp(20), 0)
        libSearch = search

        val cats = LinearLayout(this)
        cats.orientation = LinearLayout.VERTICAL
        val results = LinearLayout(this)
        results.orientation = LinearLayout.VERTICAL
        results.visibility = View.GONE
        fillCategories(cats)

        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty().trim()
                results.removeAllViews()
                if (q.isEmpty()) {
                    results.visibility = View.GONE
                    cats.visibility = View.VISIBLE
                } else {
                    cats.visibility = View.GONE
                    results.visibility = View.VISIBLE
                    results.addView(gridOf(allApps.filter { it.label.contains(q, true) }, 0))
                }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        col.addView(search, lp(MATCH, dp(44)).apply { bottomMargin = dp(12) })
        col.addView(cats, lp(MATCH, WRAP))
        col.addView(results, lp(MATCH, WRAP))
        sv.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        sv.setOnLongClickListener { openEditor(); true }
        return sv
    }

    private fun fillCategories(container: LinearLayout) {
        val order = listOf(
            "Общение", "Развлечения", "Креативность", "Игры",
            "Продуктивность", "Путешествия", "Информация и чтение", "Утилиты"
        )
        val entries = allApps.groupBy { it.category }.entries.sortedBy {
            val i = order.indexOf(it.key)
            if (i < 0) 99 else i
        }
        val cardW = (resources.displayMetrics.widthPixels - dp(32) - dp(24)) / 2
        var i = 0
        while (i < entries.size) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for (k in 0..1) {
                val e = entries.getOrNull(i + k)
                val holder: View = if (e != null) categoryCard(e.key, e.value, cardW) else View(this)
                row.addView(holder, lp(0, WRAP, 1f).apply { setMargins(dp(6), dp(8), dp(6), dp(8)) })
            }
            container.addView(row, lp(MATCH, WRAP))
            i += 2
        }
    }

    private fun categoryCard(name: String, apps: List<AppItem>, cardW: Int): View {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        val card = FrameLayout(this)
        card.background = glass(dp(26).toFloat(), 70, 35)
        card.setPadding(dp(10), dp(10), dp(10), dp(10))
        card.setOnClickListener { showCategory(name, apps) }
        val inner = cardW - dp(20)
        val mini = (inner - dp(8)) / 2
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        for (r in 0..1) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for (k in 0..1) {
                val idx = r * 2 + k
                val more = apps.size > 4 && idx == 3
                val v: View = when {
                    more -> moreTile(apps.size - 3, mini)
                    idx < apps.size -> miniIcon(apps[idx], mini)
                    else -> View(this)
                }
                row.addView(v, lp(mini, mini).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            grid.addView(row)
        }
        card.addView(grid, FrameLayout.LayoutParams(WRAP, WRAP))
        wrap.addView(card, lp(MATCH, WRAP))
        val l = txt(name, 12f)
        l.gravity = Gravity.CENTER
        l.setPadding(0, dp(6), 0, 0)
        l.setShadowLayer(4f, 0f, 1f, Color.argb(120, 0, 0, 0))
        wrap.addView(l, lp(MATCH, WRAP))
        return wrap
    }

    private fun miniIcon(app: AppItem, px: Int): View {
        val t = tile(app.icon, px)
        t.setOnClickListener { launchApp(app.pkg, t) }
        t.setOnLongClickListener { showAppMenu(app); true }
        return t
    }

    private fun moreTile(n: Int, px: Int): View {
        val f = FrameLayout(this)
        f.background = glass(px * roundPct / 100f, glassAlpha + 20, glassAlpha)
        val t = txt("+$n", 14f, true)
        t.gravity = Gravity.CENTER
        f.addView(t, FrameLayout.LayoutParams(MATCH, MATCH))
        return f
    }

    private fun showCategory(name: String, apps: List<AppItem>) {
        closeOverlay()
        val dim = FrameLayout(this)
        dim.setBackgroundColor(Color.argb(120, 0, 0, 0))
        dim.isClickable = true
        dim.setOnClickListener { closeOverlay() }
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = darkGlass(dp(28).toFloat(), false)
        panel.setPadding(dp(14), dp(16), dp(14), dp(16))
        panel.isClickable = true
        val title = txt(name, 18f, true)
        title.setPadding(dp(6), 0, 0, dp(10))
        panel.addView(title, lp(MATCH, WRAP))
        val sv = ScrollView(this)
        sv.addView(gridOf(apps, 0))
        val rowsNeeded = (apps.size + cols - 1) / cols
        val est = rowsNeeded * (dp(iconSize) + dp(40))
        val maxH = (resources.displayMetrics.heightPixels * 0.6f).toInt()
        panel.addView(sv, lp(MATCH, minOf(est, maxH)))
        dim.addView(panel, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER).apply {
            setMargins(dp(16), dp(16), dp(16), dp(16))
        })
        root.addView(dim, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay = dim
    }

    private fun closeOverlay() {
        overlay?.let { root.removeView(it) }
        overlay = null
    }

    private fun showAppMenu(app: AppItem) {
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(arrayOf("Удалить приложение", "Редактор лаунчера")) { _, which ->
                if (which == 0) {
                    startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}")))
                } else {
                    openEditor()
                }
            }
            .show()
    }

    private fun loadDock() {
        dock.removeAllViews()
        val size = dp(iconSize)
        val targets = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
        )
        for (target in targets) {
            val ri = packageManager.resolveActivity(target, PackageManager.MATCH_DEFAULT_ONLY)
            if (ri == null || ri.activityInfo.packageName == "android") continue
            val t = tile(ri.loadIcon(packageManager), size)
            t.setOnClickListener { startWithAnim(target, t) }
            val slot = FrameLayout(this)
            slot.addView(t, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            dock.addView(slot, lp(0, WRAP, 1f))
        }
    }

    private fun launchApp(pkg: String, anchor: View) {
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return
        startWithAnim(intent, anchor)
    }

    private fun startWithAnim(intent: Intent, anchor: View?) {
        val dur = animMs.toLong()
        try {
            when (animMode) {
                0 -> {
                    val a = anchor ?: pager
                    val opts = ActivityOptions.makeScaleUpAnimation(a, 0, 0, a.width, a.height)
                    startActivity(intent, opts.toBundle())
                    pager.animate().scaleX(1.12f).scaleY(1.12f).alpha(0f).setDuration(dur).start()
                    bottomBar.animate().alpha(0f).setDuration(dur).start()
                }
                1 -> fadeBlurOut {
                    startActivity(intent)
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                }
                2 -> {
                    startActivity(intent)
                    overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right)
                }
                else -> {
                    startActivity(intent)
                    overridePendingTransition(0, 0)
                }
            }
        } catch (e: Exception) {
            // приложение не удалось открыть
        }
    }

    private fun fadeBlurOut(then: () -> Unit) {
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = animMs.toLong()
        va.addUpdateListener {
            val t = it.animatedValue as Float
            pager.alpha = 1f - t
            pager.scaleX = 1f + 0.08f * t
            pager.scaleY = 1f + 0.08f * t
            bottomBar.alpha = 1f - t
            setBlur(pager, blurMax * t)
        }
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                then()
            }
        })
        va.start()
    }

    private fun focusLibrarySearch() {
        pager.setCurrentItem(pageViews.size - 1, true)
        pager.postDelayed({
            libSearch?.let {
                it.requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(it, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 350)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(pager.windowToken, 0)
        libSearch?.clearFocus()
    }

    private fun refresh() {
        val cur = pager.currentItem
        buildPages()
        pagerAdapter.notifyDataSetChanged()
        pager.setCurrentItem(minOf(cur, pageViews.size - 1), false)
        loadDock()
    }

    private fun openEditor() {
        if (editor != null) return
        closeOverlay()
        val dim = FrameLayout(this)
        dim.setBackgroundColor(Color.argb(50, 0, 0, 0))
        dim.isClickable = true

        val sheetH = (resources.displayMetrics.heightPixels * 0.58f).toInt()
        val sheet = LinearLayout(this)
        sheet.orientation = LinearLayout.VERTICAL
        sheet.background = darkGlass(dp(28).toFloat(), true)
        sheet.isClickable = true

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(20), dp(16), dp(16), dp(8))
        head.addView(txt("Редактор лаунчера", 18f, true), lp(0, WRAP, 1f))
        val done = txt("Готово", 14f, true, Color.BLACK)
        done.background = glass(dp(16).toFloat(), 235, 200)
        done.setPadding(dp(16), dp(7), dp(16), dp(7))
        done.setOnClickListener { closeEditor() }
        head.addView(done, lp(WRAP, WRAP))
        sheet.addView(head, lp(MATCH, WRAP))

        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(20), 0, dp(20), dp(24))

        body.addView(sectionTitle("Пиктограммы"))
        body.addView(chipRow("Стиль иконок", listOf("Цветные", "Стекло"), pi("style", 0)) {
            save("style", it); refresh()
        })
        body.addView(seekRow("Размер", 44, 76, pi("size", 60)) { save("size", it); refresh() })
        body.addView(seekRow("Скругление", 0, 50, pi("round", 28)) { save("round", it); refresh() })
        body.addView(seekRow("Прозрачность стекла", 10, 120, pi("glass", 70)) {
            save("glass", it); refresh()
        })
        body.addView(chipRow("Колонок", listOf("4", "5", "6"), cols - 4) {
            save("cols", it + 4); refresh()
        })
        body.addView(switchRow("Подписи под иконками", showLabels) { save("labels", it); refresh() })

        body.addView(sectionTitle("Анимации"))
        body.addView(chipRow(
            "Открытие приложения",
            listOf("Из иконки", "Размытие", "Сдвиг", "Без анимации"),
            animMode
        ) { save("anim", it) })
        body.addView(seekRow("Скорость, мс", 120, 600, animMs) { save("animms", it) })
        body.addView(switchRow("Размытие при перелистывании", swipeBlur) { save("swipeblur", it) })
        body.addView(seekRow("Сила размытия", 0, 40, blurMax) { save("blurmax", it) })

        body.addView(sectionTitle("Остров и статус-бар"))
        body.addView(switchRow("Динамический остров", pb("island", true)) {
            save("island", it); layoutTop()
        })
        body.addView(switchRow("Подогнать под камеру", pb("autofit", true)) {
            save("autofit", it); layoutTop()
        })
        body.addView(seekRow("Ширина острова", 80, 180, pi("iw", 120)) { save("iw", it); layoutTop() })
        body.addView(seekRow("Высота острова", 24, 44, pi("ih", 36)) { save("ih", it); layoutTop() })
        body.addView(seekRow("Отступ сверху", 0, 30, pi("itop", 11)) { save("itop", it); layoutTop() })
        body.addView(switchRow("Свой статус-бар (скрыть системный)", pb("ownstatus", true)) {
            save("ownstatus", it); layoutTop(); applySystemBars()
        })

        val sv = ScrollView(this)
        sv.addView(body)
        sheet.addView(sv, lp(MATCH, 0, 1f))

        dim.addView(sheet, FrameLayout.LayoutParams(MATCH, sheetH, Gravity.BOTTOM))
        root.addView(dim, FrameLayout.LayoutParams(MATCH, MATCH))
        editor = dim

        pager.animate().scaleX(0.78f).scaleY(0.78f).translationY(-dp(30).toFloat()).setDuration(220).start()
        bottomBar.animate().alpha(0f).setDuration(150).start()
    }

    private fun closeEditor() {
        val e = editor ?: return
        root.removeView(e)
        editor = null
        pager.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(220).start()
        val show = pager.currentItem < pageViews.size - 1
        bottomBar.animate().alpha(if (show) 1f else 0f).setDuration(220).start()
    }

    private fun sectionTitle(s: String): View {
        val t = txt(s, 13f, true, Color.argb(170, 255, 255, 255))
        t.setPadding(0, dp(16), 0, dp(4))
        return t
    }

    private fun seekRow(title: String, lo: Int, hi: Int, cur: Int, onCommit: (Int) -> Unit): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(6), 0, dp(6))
        val tv = txt("$title: $cur", 14f)
        val sb = SeekBar(this)
        sb.max = hi - lo
        sb.progress = cur - lo
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tv.text = "$title: ${p + lo}"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                onCommit((s?.progress ?: 0) + lo)
            }
        })
        box.addView(tv, lp(MATCH, WRAP))
        box.addView(sb, lp(MATCH, WRAP))
        return box
    }

    private fun switchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit): View {
        val sw = Switch(this)
        sw.text = title
        sw.textSize = 14f
        sw.setTextColor(Color.WHITE)
        sw.isChecked = on
        sw.setPadding(0, dp(8), 0, dp(8))
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        return sw
    }

    private fun chipRow(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(6), 0, dp(6))
        box.addView(txt(title, 14f), lp(MATCH, WRAP))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val chips = mutableListOf<TextView>()
        fun paint(sel: Int) {
            chips.forEachIndexed { i, c ->
                val on = i == sel
                c.background = glass(dp(16).toFloat(), if (on) 235 else 60, if (on) 200 else 30)
                c.setTextColor(if (on) Color.BLACK else Color.WHITE)
            }
        }
        options.forEachIndexed { i, name ->
            val chip = txt(name, 13f)
            chip.setPadding(dp(14), dp(7), dp(14), dp(7))
            chip.setOnClickListener { paint(i); onSelect(i) }
            chips.add(chip)
            row.addView(chip, lp(WRAP, WRAP).apply { rightMargin = dp(8); topMargin = dp(6) })
        }
        paint(selected)
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        box.addView(hs, lp(MATCH, WRAP))
        return box
    }
}
