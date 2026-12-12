package com.example.mylauncher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Полоска жестов поверх всех приложений.
 * Окно привязано к низу экрана, поэтому при повороте телефона
 * полоска остаётся у нижнего края экрана (как на iPhone).
 * Свайп вверх по полоске = домой.
 */
class BarAccessibilityService : AccessibilityService() {

    private var wm: WindowManager? = null
    private var bar: View? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .edit().putBoolean("bar_service", true).apply()
        addBar()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        removeBar()
        getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .edit().putBoolean("bar_service", false).apply()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeBar()
        super.onDestroy()
    }

    private fun addBar() {
        if (bar != null) return
        val d = resources.displayMetrics.density
        val manager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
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
        manager.addView(view, lp)
        wm = manager
        bar = view
    }

    private fun removeBar() {
        try {
            bar?.let { wm?.removeView(it) }
        } catch (e: Exception) {
        }
        bar = null
    }
}

private class OverlayBarView(ctx: Context, val onSwipeUp: () -> Unit) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(240, 255, 255, 255) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 0, 0, 0) }
    private val rect = RectF()
    private var downY = 0f

    override fun onDraw(canvas: Canvas) {
        val bw = 134f * d
        val bh = 5f * d
        val left = (width - bw) / 2f
        val top = height - 8f * d - bh
        // тёмная окантовка, чтобы полоска была видна на белом фоне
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
