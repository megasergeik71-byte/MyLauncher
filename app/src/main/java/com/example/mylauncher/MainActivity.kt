package com.example.mylauncher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class MainActivity : Activity() {

    data class AppItem(val label: String, val pkg: String, val icon: Drawable, val category: String)

    private val prefs by lazy { getSharedPreferences("cfg", MODE_PRIVATE) }
    private var allApps = listOf<AppItem>()
    private var pageViews = listOf<View>()
    private lateinit var root: FrameLayout
    private lateinit var pager: ViewPager
    private lateinit var bottomBar: LinearLayout
    private lateinit var dock: LinearLayout
    private var libSearch: EditText? = null
    private var overlay: View? = null
    private var editor: View? = null
    private val pagerAdapter = PagesAdapter()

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
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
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
        col.setPadding(dp(16), dp(48), dp(16), dp(150))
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
        col.setPadding(dp(16), dp(48), dp(16), dp(32))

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
        panel.orientation = LinearLayout.VERTI
